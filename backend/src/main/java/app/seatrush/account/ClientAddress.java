package app.seatrush.account;

import jakarta.servlet.http.HttpServletRequest;
import java.net.Inet6Address;
import java.net.InetAddress;

public final class ClientAddress {
    private static final boolean TRUST_CLOUDFLARE = Boolean.parseBoolean(
        System.getenv().getOrDefault("SEATRUSH_TRUST_CLOUDFLARE", "false"));

    private ClientAddress() {}

    public static String from(HttpServletRequest request) {
        return from(request, TRUST_CLOUDFLARE);
    }

    static String from(HttpServletRequest request, boolean trustCloudflare) {
        if (trustCloudflare) {
            String cloudflare = request.getHeader("CF-Connecting-IP");
            if (literal(cloudflare)) return cloudflare.strip().toLowerCase(java.util.Locale.ROOT);
        }
        return request.getRemoteAddr();
    }

    private static boolean literal(String value) {
        if (value == null || value.isBlank() || value.length() > 45) return false;
        try {
            String candidate = value.strip();
            if (candidate.contains(":")) return candidate.matches("[0-9a-fA-F:.]+")
                && InetAddress.getByName(candidate) instanceof Inet6Address;
            if (!candidate.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) return false;
            for (String part : candidate.split("\\.")) if (Integer.parseInt(part) > 255) return false;
            return true;
        } catch (Exception malformed) {
            return false;
        }
    }
}
