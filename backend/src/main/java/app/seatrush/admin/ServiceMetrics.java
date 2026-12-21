package app.seatrush.admin;

import io.micrometer.core.instrument.MeterRegistry;
import java.lang.management.ManagementFactory;
import java.util.concurrent.TimeUnit;

// Expose only aggregates behind the existing admin gate, never individual paths or tags.
record ServiceMetrics(long uptimeSeconds, long requests, long errors, long limited,
                      long meanMillis, long heapUsedMb, long heapMaxMb) {
    static ServiceMetrics read(MeterRegistry registry) {
        long requests = 0, errors = 0;
        long limited = (long) registry.counter("seatrush.requests.limited").count();
        double millis = 0;
        for (var timer : registry.find("http.server.requests").timers()) {
            var uri = timer.getId().getTag("uri");
            if (uri == null || !uri.startsWith("/api/") || uri.endsWith("/stream")) continue;
            var status = timer.getId().getTag("status");
            long count = timer.count();
            requests += count;
            millis += timer.totalTime(TimeUnit.MILLISECONDS);
            if (status != null && status.startsWith("5")) errors += count;
        }
        var heap = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();
        return new ServiceMetrics(ManagementFactory.getRuntimeMXBean().getUptime() / 1000, requests,
            errors, limited, requests == 0 ? 0 : Math.round(millis / requests),
            heap.getUsed() >> 20, heap.getMax() >> 20);
    }
}
