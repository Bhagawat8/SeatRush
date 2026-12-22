package app.seatrush.booking;

import java.io.IOException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@Component
@EnableScheduling
class BookingFeed {
    record Changed(long showId) {}
    private final ConcurrentHashMap<Long, Set<SseEmitter>> byShow = new ConcurrentHashMap<>();
    private final java.util.Map<String,Integer> connections = new java.util.HashMap<>();
    private int total;
    private final java.util.concurrent.ExecutorService writes = new java.util.concurrent.ThreadPoolExecutor(
        4, 4, 30, java.util.concurrent.TimeUnit.SECONDS, new java.util.concurrent.ArrayBlockingQueue<>(256),
        Thread.ofPlatform().daemon().factory(), new java.util.concurrent.ThreadPoolExecutor.DiscardPolicy());
    private final Set<Long> dirty = ConcurrentHashMap.newKeySet();

    SseEmitter subscribe(long showId, String address) {
        SseEmitter client = new SseEmitter(300_000L);
        synchronized (this) {
            if (total >= 128 || connections.getOrDefault(address, 0) >= 6)
                throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.TOO_MANY_REQUESTS);
            total++;
            connections.merge(address, 1, Integer::sum);
            byShow.computeIfAbsent(showId, ignored -> ConcurrentHashMap.newKeySet()).add(client);
        }
        Runnable remove = () -> remove(showId, client, address);
        client.onCompletion(remove);
        client.onTimeout(remove);
        client.onError(error -> remove.run());
        writes.execute(() -> send(client, "refresh"));
        return client;
    }

    private synchronized void remove(long showId, SseEmitter client, String address) {
        Set<SseEmitter> set = byShow.get(showId);
        if (set != null && set.remove(client)) {
            total--;
            connections.computeIfPresent(address, (k, n) -> n <= 1 ? null : n - 1);
            if (set.isEmpty()) byShow.remove(showId, set);
        }
    }

    @TransactionalEventListener
    void onCommit(Changed update) {
        dirty.add(update.showId());
    }

    // Coalesce bursts of changes. Network I/O never runs inside a booking transaction.
    @Scheduled(fixedDelay = 250)
    void flush() {
        for (Long showId : dirty) {
            if (dirty.remove(showId)) {
                Set<SseEmitter> viewers = byShow.get(showId);
                if (viewers != null) viewers.forEach(client -> writes.execute(() -> send(client, "refresh")));
            }
        }
    }

    @Scheduled(fixedDelay = 15000)
    void heartbeat() {
        byShow.values().forEach(set -> set.forEach(client -> writes.execute(() -> send(client, "heartbeat"))));
    }

    private void send(SseEmitter client, String name) {
        try {
            client.send(SseEmitter.event().name(name).data("1"));
        } catch (IOException | IllegalStateException closed) {
            client.completeWithError(closed);
        }
    }
}
