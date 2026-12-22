package app.seatrush.account;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

// One instance per JVM. Never trust a raw forwarding header as a client identifier.
final class RequestLimits extends OncePerRequestFilter {
    private final Map<String, Integer> counts = new HashMap<>();
    private final io.micrometer.core.instrument.Counter rejected;

    private final java.time.Clock clock;

    RequestLimits(io.micrometer.core.instrument.MeterRegistry registry, java.time.Clock clock) {
        this.clock = clock;
        rejected = registry.counter("seatrush.requests.limited");
    }

    private long minute = -1;

    synchronized boolean allow(String key, int limit, long bucket) {
        if (minute != bucket) {
            minute = bucket;
            counts.clear();
        }
        int count = counts.getOrDefault(key, 0);
        if (count == 0 && counts.size() >= 8192) {
            // Continue serving new clients with a bounded overflow pool shared by hash bucket.
            key = "overflow:" + Math.floorMod(key.hashCode(), 8192);
            count = counts.getOrDefault(key, 0);
        }
        if (count >= limit) return false;
        counts.put(key, count + 1);
        return true;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getServletPath();
        int limit = switch (path) {
            case "/api/accounts", "/api/login" -> 15;
            case "/api/accounts/demo", "/api/accounts/complete" -> 10;
            case "/api/accounts/recover", "/api/accounts/verify" -> 5;
            case "/api/guide" -> 60;
            default -> 0;
        };
        String group = path;
        if (path.startsWith("/api/admin/") || path.startsWith("/api/gate/")) {
            group = "staff";
            limit = 90;
        } else if (path.startsWith("/api/shows/") && path.endsWith("/holds")) {
            group = "holds";
            limit = 30;
        }
        long now = clock.millis();
        if (limit > 0 && !allow(group + ":" + ClientAddress.from(request), limit, TimeUnit.MILLISECONDS.toMinutes(now))) {
            rejected.increment();
            response.setHeader("Retry-After", Long.toString(60 - (now / 1000) % 60));
            response.setStatus(429);
            return;
        }
        chain.doFilter(request, response);
    }
}
