package app.seatrush.booking;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.springframework.http.HttpStatus.*;

@Component
class Razorpay {
    record Payment(String id, String state) {}
    record Refund(String id, String state) {}

    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private final ObjectMapper json;
    private final String base;
    private final String key;
    private final String secret;
    private final String webhookSecret;
    private final boolean demo;

    @Autowired
    Razorpay(ObjectMapper json, Environment env, @Value("${RAZORPAY_KEY_ID:}") String key,
             @Value("${RAZORPAY_KEY_SECRET:}") String secret,
             @Value("${RAZORPAY_WEBHOOK_SECRET:}") String webhookSecret) {
        this(json, "https://api.razorpay.com/v1", key, secret, webhookSecret, env.matchesProfiles("demo", "showcase"));
    }

    Razorpay(ObjectMapper json, String base, String key, String secret, String webhookSecret, boolean demo) {
        this.json = json;
        this.base = base;
        this.key = key;
        this.secret = secret;
        this.webhookSecret = webhookSecret;
        this.demo = demo;
        if (!(key.isBlank() && secret.isBlank()) && (!key.matches("rzp_test_[A-Za-z0-9]+") || secret.isBlank())) {
            throw new IllegalStateException("Configure both Razorpay test credentials. Live keys are disabled.");
        }
    }

    String mode() {
        if (!key.isBlank()) return "RAZORPAY_TEST";
        if (demo) return "LOCAL";
        throw new ResponseStatusException(SERVICE_UNAVAILABLE);
    }

    String publicKey() { return key; }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(BAD_GATEWAY, "Gateway response unavailable");
    }

    private JsonNode call(String path, Map<String, Object> body, UUID refundKey) {
        if (key.isBlank()) throw unavailable();
        var request = HttpRequest.newBuilder(URI.create(base + path))
            .timeout(Duration.ofSeconds(7))
            .header("Authorization", "Basic " + Base64.getEncoder().encodeToString((key + ":" + secret).getBytes(UTF_8)));
        if (refundKey != null) request.header("X-Refund-Idempotency", refundKey.toString());
        if (body != null) request.header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        try {
            var response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() / 100 != 2) throw unavailable();
            return json.readTree(response.body());
        } catch (IOException | tools.jackson.core.JacksonException e) {
            throw unavailable();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw unavailable();
        }
    }

    private void validateAmount(JsonNode data, long amount) {
        if (!data.path("amount").isIntegralNumber() || data.path("amount").asLong() != amount
                || !"INR".equals(data.path("currency").asString())) throw unavailable();
    }

    String order(UUID receipt, long amount) {
        if (mode().equals("LOCAL")) return "local_" + receipt;
        var order = call("/orders", Map.of("amount", amount, "currency", "INR", "receipt", receipt.toString()), null);
        validateAmount(order, amount);
        String id = order.path("id").asString("");
        if (!id.matches("order_[A-Za-z0-9]+") || !receipt.toString().equals(order.path("receipt").asString())) {
            throw unavailable();
        }
        return id;
    }

    private static void authenticate(byte[] data, String signature, String signingKey) {
        if (signingKey.isBlank() || signature == null || !signature.matches("[0-9a-fA-F]{64}")) {
            throw new ResponseStatusException(FORBIDDEN);
        }
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(signingKey.getBytes(UTF_8), "HmacSHA256"));
            if (!MessageDigest.isEqual(mac.doFinal(data), HexFormat.of().parseHex(signature))) {
                throw new ResponseStatusException(FORBIDDEN);
            }
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    Payment verify(String order, long amount, String payment, String signature) {
        if (payment == null || !payment.matches("pay_[A-Za-z0-9]+")) throw new ResponseStatusException(BAD_REQUEST);
        authenticate((order + "|" + payment).getBytes(UTF_8), signature, secret);
        var data = call("/payments/" + payment, null, null);
        if (!payment.equals(data.path("id").asString())) throw unavailable();
        return inspect(data, order, amount);
    }

    JsonNode webhook(byte[] body, String signature) {
        authenticate(body, signature, webhookSecret);
        return json.readTree(body).path("payload");
    }

    private Payment inspect(JsonNode data, String order, long amount) {
        validateAmount(data, amount);
        String id = data.path("id").asString("");
        if (!order.equals(data.path("order_id").asString()) || !id.matches("pay_[A-Za-z0-9]+")) throw unavailable();
        String state = switch (data.path("status").asString("")) {
            case "captured" -> data.path("captured").asBoolean(false) && data.path("amount_refunded").asLong(0) == 0
                ? "PAID" : "VERIFYING";
            case "failed" -> "FAILED";
            default -> "VERIFYING";
        };
        return new Payment(id, state);
    }

    Payment lookup(String order, long amount) {
        var items = call("/orders/" + order + "/payments", null, null).path("items");
        if (!items.isArray()) throw unavailable();
        Payment best = null;
        for (var item : items) {
            var payment = inspect(item, order, amount);
            if ("PAID".equals(payment.state())) return payment;
            if (best == null || "VERIFYING".equals(payment.state())) best = payment;
        }
        return best;
    }

    Refund refund(String payment, long amount, UUID refundKey, String existing) {
        String path = "/payments/" + payment;
        var data = existing == null
            ? call(path + "/refund", Map.of("amount", amount, "speed", "normal"), refundKey)
            : call(path + "/refunds/" + existing, null, null);
        validateAmount(data, amount);
        String id = data.path("id").asString("");
        if (!id.matches("rfnd_[A-Za-z0-9]+") || !payment.equals(data.path("payment_id").asString())
                || (existing != null && !id.equals(existing))) throw unavailable();
        return new Refund(id, switch (data.path("status").asString("")) {
            case "processed" -> "REFUNDED";
            case "failed" -> "REFUND_FAILED";
            default -> "REFUND_PENDING";
        });
    }
}
