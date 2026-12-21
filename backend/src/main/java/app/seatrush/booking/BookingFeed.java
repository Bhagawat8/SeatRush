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
    private final ConcurrentHashMap<SseEmitter, Long> viewers = new ConcurrentHashMap<>();
    private final Set<Long> dirty = ConcurrentHashMap.newKeySet();

    SseEmitter subscribe(long showId) {
        var client = new SseEmitter(300_000L);
        client.onCompletion(() -> viewers.remove(client));
        client.onTimeout(() -> viewers.remove(client));
        client.onError(error -> viewers.remove(client));
        viewers.put(client, showId);
        send(client, "refresh");
        return client;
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
                viewers.forEach((client, target) -> {
                    if (target.equals(showId)) send(client, "refresh");
                });
            }
        }
    }

    @Scheduled(fixedDelay = 15000)
    void heartbeat() {
        viewers.keySet().forEach(client -> send(client, "heartbeat"));
    }

    private void send(SseEmitter client, String name) {
        try {
            client.send(SseEmitter.event().name(name).data("1"));
        } catch (IOException | IllegalStateException closed) {
            viewers.remove(client);
        }
    }
}
