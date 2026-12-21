package app.seatrush.account;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import static org.junit.jupiter.api.Assertions.*;

class RequestLimitsTests {
    private static final java.time.Clock CLOCK = java.time.Clock.fixed(java.time.Instant.EPOCH, java.time.ZoneOffset.UTC);

    @Test
    void bucketsAreIndependentAndExpire() {
        var limits = new RequestLimits(new SimpleMeterRegistry(), CLOCK);
        assertTrue(limits.allow("a", 1, 100));
        assertFalse(limits.allow("a", 1, 100));
        assertTrue(limits.allow("b", 1, 100));
        assertTrue(limits.allow("a", 1, 101));
    }

    @Test
    void throttlesBeforeAuthenticationAndIgnoresSpoofedHeaders() throws Exception {
        var registry = new SimpleMeterRegistry();
        var limits = new RequestLimits(registry, CLOCK);
        for (int i = 1; i <= 16; i++) {
            var request = new MockHttpServletRequest("POST", "/api/login");
            request.setServletPath("/api/login");
            request.addHeader("X-Forwarded-For", "192.0.2." + i);
            var response = new MockHttpServletResponse();
            limits.doFilter(request, response, (req, res) -> response.setStatus(204));
            assertEquals(i <= 15 ? 204 : 429, response.getStatus());
            if (i == 16) assertNotNull(response.getHeader("Retry-After"));
        }
        assertEquals(1, registry.get("seatrush.requests.limited").counter().count());
    }
}
