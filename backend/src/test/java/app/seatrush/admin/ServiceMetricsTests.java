package app.seatrush.admin;

import java.util.concurrent.TimeUnit;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ServiceMetricsTests {
    @Test
    void onlyCompletedApiRequestsContributeToResponseTime() {
        var registry = new SimpleMeterRegistry();
        registry.timer("http.server.requests", "uri", "/api/session", "status", "200").record(20, TimeUnit.MILLISECONDS);
        registry.timer("http.server.requests", "uri", "/api/shows", "status", "500").record(60, TimeUnit.MILLISECONDS);
        registry.timer("http.server.requests", "uri", "/api/shows/{id}/stream").record(5, TimeUnit.MINUTES);
        registry.timer("http.server.requests", "uri", "/assets/app.js").record(2, TimeUnit.SECONDS);
        registry.counter("seatrush.requests.limited").increment();
        var metrics = ServiceMetrics.read(registry);
        assertEquals(2, metrics.requests());
        assertEquals(1, metrics.errors());
        assertEquals(1, metrics.limited());
        assertEquals(40, metrics.meanMillis());
        assertTrue(metrics.heapMaxMb() > 0);
    }
}
