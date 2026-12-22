package app.seatrush.account;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import static org.junit.jupiter.api.Assertions.*;

class ClientAddressTests {
    @Test
    void ignoresSpoofableHeadersByDefault() {
        var request = new MockHttpServletRequest();
        request.setRemoteAddr("10.0.0.8");
        request.addHeader("X-Forwarded-For", "198.51.100.12");
        request.addHeader("CF-Connecting-IP", "203.0.113.18");
        assertEquals("10.0.0.8", ClientAddress.from(request, false));
        assertEquals("10.0.0.8", ClientAddress.from(request));
    }

    @Test
    void readsValidatedCloudflareAddressWhenExplicitlyTrusted() {
        var request = new MockHttpServletRequest();
        request.setRemoteAddr("10.0.0.8");
        request.addHeader("X-Forwarded-For","198.51.100.12");
        request.addHeader("CF-Connecting-IP","203.0.113.18");
        assertEquals("203.0.113.18",ClientAddress.from(request, true));
        request.removeHeader("CF-Connecting-IP");
        assertEquals("10.0.0.8",ClientAddress.from(request, true));
        request.addHeader("CF-Connecting-IP","attacker.example");
        assertEquals("10.0.0.8",ClientAddress.from(request, true));
        request.removeHeader("CF-Connecting-IP");
        request.addHeader("CF-Connecting-IP","2001:db8::1");
        assertEquals("2001:db8::1",ClientAddress.from(request, true));
    }

    @Test
    void rejectsMalformedAddress() {
        var request=new MockHttpServletRequest();
        request.setRemoteAddr("127.0.0.1");
        request.addHeader("CF-Connecting-IP","999.999.1.1");
        assertEquals("127.0.0.1",ClientAddress.from(request, true));
    }
}
