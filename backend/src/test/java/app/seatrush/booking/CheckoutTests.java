package app.seatrush.booking;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
    "spring.flyway.default-schema=seatrush_test",
    "spring.datasource.hikari.schema=seatrush_test"
})
@ActiveProfiles("demo")
@Transactional
class CheckoutTests {
    @Autowired BookingService bookings;
    @Autowired BookingController inventory;
    @Autowired TransactionTemplate tx;
    @Autowired JdbcClient db;
    @Autowired ObjectMapper json;
    @Autowired TicketDelivery delivery;
    @Autowired TicketService tickets;

    private HttpServer mock;
    private CheckoutService checkout;
    private final String email = UUID.randomUUID() + "@example.test";
    private long show;
    private UUID id;
    private volatile long amount;
    private volatile String paymentStatus = "captured";
    private volatile String refundStatus = "processed";
    private volatile boolean refundOffline;
    private volatile String currency = "INR";
    private final List<String> refundKeys = new CopyOnWriteArrayList<>();

    @BeforeEach
    void prepare() throws Exception {
        db.sql("INSERT INTO accounts(email,password_hash) VALUES (?, 'disabled')").param(email).update();
        show = db.sql("SELECT id FROM shows WHERE admission='RESERVED' AND starts_at > now() ORDER BY id LIMIT 1")
            .query(Long.class).single();
        id = bookings.hold(email, show, UUID.randomUUID(), List.of(21, 22), 0).id();
        mock = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mock.createContext("/v1/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            int code = 200;
            Object response;
            if (path.equals("/v1/orders")) {
                var input = json.readTree(exchange.getRequestBody());
                amount = input.path("amount").asLong();
                response = Map.of("id","order_123","receipt",input.path("receipt").asString(),
                    "amount",amount,"currency","INR");
            } else if (path.equals("/v1/payments/pay_abc/refund") || path.equals("/v1/payments/pay_abc/refunds/rfnd_123")) {
                if ("POST".equals(exchange.getRequestMethod())) {
                    refundKeys.add(exchange.getRequestHeaders().getFirst("X-Refund-Idempotency"));
                    if (json.readTree(exchange.getRequestBody()).path("amount").asLong() != amount) code = 400;
                }
                if (refundOffline) code = 503;
                response = Map.of("id","rfnd_123","payment_id","pay_abc","status",refundStatus,"amount",amount,"currency","INR");
            } else {
                var payment = Map.of("id","pay_abc","order_id","order_123","status",paymentStatus,
                    "captured",paymentStatus.equals("captured"),"currency",currency,"amount",amount);
                if (path.equals("/v1/orders/order_123/payments")) response = Map.of("items",List.of(payment));
                else if (path.equals("/v1/payments/pay_abc")) response = payment;
                else { response = Map.of(); code = 404; }
            }
            byte[] bytes = json.writeValueAsBytes(response);
            exchange.sendResponseHeaders(code, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        mock.start();
        checkout = new CheckoutService(db, bookings, tx, new Razorpay(json,
            "http://127.0.0.1:" + mock.getAddress().getPort() + "/v1", "rzp_test_example", "fixture", "hook", true), delivery);
    }

    @AfterEach
    void stop() { if (mock != null) mock.stop(0); }

    private String signature(String value, String key) throws Exception {
        Mac hmac = Mac.getInstance("HmacSHA256");
        hmac.init(new SecretKeySpec(key.getBytes(UTF_8), "HmacSHA256"));
        return HexFormat.of().formatHex(hmac.doFinal(value.getBytes(UTF_8)));
    }

    private CheckoutService.Callback callback() throws Exception {
        return new CheckoutService.Callback("order_123", "pay_abc", signature("order_123|pay_abc", "fixture"));
    }

    private void fails(int status, Runnable action) {
        assertEquals(status, assertThrows(ResponseStatusException.class, action::run).getStatusCode().value());
    }

    @Test
    void discountsAreServerPricedAndCallbacksRequireValidEvidence() throws Exception {
        var order = checkout.start(id, email, "RUSH10");
        long total = db.sql("SELECT sum(price_paise) FROM reservation_items WHERE reservation_id=?").param(id)
            .query(Long.class).single();
        assertEquals(total - total / 10, order.amount());
        assertEquals(order.orderId(), checkout.start(id, email, "").orderId());
        var valid = callback();
        fails(403, () -> checkout.verify(id, email, new CheckoutService.Callback("order_123","pay_abc","0".repeat(64))));
        fails(400, () -> checkout.verify(id, email, new CheckoutService.Callback("order_other","pay_abc",valid.razorpay_signature())));
        fails(403, () -> checkout.simulate(id, email, true));
        fails(404, () -> checkout.verify(id, "other@example.test", valid));
        currency = "USD";
        fails(502, () -> checkout.verify(id, email, valid));
        currency = "INR";
        amount++;
        fails(502, () -> checkout.verify(id, email, valid));
        amount--;
        paymentStatus = "authorized";
        assertEquals("VERIFYING", checkout.verify(id, email, valid).state());
        assertEquals("HELD", inventory.inventory(show, null).units().get(20).state());
        paymentStatus = "captured";
        assertEquals("PAID", checkout.verify(id, email, valid).state());
        assertEquals("PAID", checkout.verify(id, email, valid).state());
        assertEquals("BOOKED", inventory.inventory(show, null).units().get(20).state());
    }

    @Test
    void missedCallbackAndRefundTimeoutRecoverWithoutDuplicateRefunds() {
        checkout.start(id, email, "");
        paymentStatus = "failed";
        assertEquals("FAILED", checkout.sync(id, email).state());
        paymentStatus = "captured";
        assertEquals("PAID", checkout.sync(id, email).state());
        fails(404, () -> checkout.cancel(id, "other@example.test"));
        refundOffline = true;
        assertEquals("REFUND_PENDING", checkout.cancel(id, email).state());
        assertEquals("AVAILABLE", inventory.inventory(show, null).units().get(20).state());
        refundOffline = false;
        refundStatus = "pending";
        assertEquals("REFUND_PENDING", checkout.sync(id, email).state());
        assertEquals(2, refundKeys.size());
        assertEquals(refundKeys.get(0), refundKeys.get(1));
        refundStatus = "processed";
        assertEquals("REFUNDED", checkout.sync(id, email).state());
        assertEquals("REFUNDED", checkout.cancel(id, email).state());
        assertEquals(2, refundKeys.size());
    }

    @Test
    void failedAuthorizationAndFailedRefundCanBeRetried() throws Exception {
        checkout.start(id, email, "");
        paymentStatus = "authorized";
        assertEquals("VERIFYING", checkout.verify(id, email, callback()).state());
        paymentStatus = "failed";
        assertEquals("FAILED", checkout.sync(id, email).state());
        paymentStatus = "captured";
        assertEquals("PAID", checkout.verify(id, email, callback()).state());
        refundStatus = "failed";
        assertEquals("REFUND_FAILED", checkout.cancel(id, email).state());
        assertEquals("REFUND_FAILED", checkout.sync(id, email).state());
        assertEquals(1, refundKeys.size());
        fails(404, () -> checkout.retryRefund(id, "other@example.test"));
        refundStatus = "processed";
        assertEquals("REFUNDED", checkout.retryRefund(id, email).state());
        assertNotEquals(refundKeys.get(0), refundKeys.get(1));
        assertEquals("REFUNDED", checkout.verify(id, email, callback()).state());
        assertEquals("AVAILABLE", inventory.inventory(show, null).units().get(20).state());
    }

    @Test
    void lateCaptureIsRefundedWithoutDisplacingNewBuyer() throws Exception {
        checkout.start(id, email, "");
        db.sql("UPDATE reservations SET expires_at=now()-interval '1 second' WHERE id=?").param(id).update();
        var next = bookings.hold(email, show, UUID.randomUUID(), List.of(21), 0);
        assertEquals("LATE_CAPTURE", checkout.verify(id, email, callback()).reason());
        assertEquals("REFUNDED", checkout.sync(id, email).state());
        assertEquals(next.id(), inventory.inventory(show, () -> email).units().get(20).mine());
    }

    @Test
    void signedWebhookWakesReconciliationAndLiveKeysAreRejected() throws Exception {
        assertThrows(IllegalStateException.class, () -> new Razorpay(json, "", "rzp_live_example", "fixture", "", true));
        checkout.start(id, email, "");
        String body = "{\"payload\":{\"payment\":{\"entity\":{\"order_id\":\"order_123\"}}}}";
        fails(403, () -> checkout.signal(body.getBytes(UTF_8), "invalid"));
        checkout.signal(body.getBytes(UTF_8), signature(body, "hook"));
        checkout.recover();
        assertEquals("PAID", checkout.history(email).getFirst().state());
    }

    @Test
    void confirmationSurvivesAnOutageAndReachesOnlyTheLocalSmtpSink() throws Exception {
        var smtp = new org.springframework.mail.javamail.JavaMailSenderImpl();
        smtp.setHost("127.0.0.1");
        smtp.setDefaultEncoding("UTF-8");
        smtp.getJavaMailProperties().setProperty("mail.smtp.localhost", "localhost");
        smtp.getJavaMailProperties().setProperty("mail.from", "tickets@example.test");
        smtp.getJavaMailProperties().setProperty("mail.smtp.timeout", "4000");
        smtp.getJavaMailProperties().setProperty("mail.smtp.connectiontimeout", "2000");
        var delivery = new TicketDelivery(db, smtp, "tickets@example.test", email, "http://localhost:5173");
        var local = new CheckoutService(db, bookings, tx, new Razorpay(json, "", "", "", "", true), delivery);
        local.start(id, email, "");
        local.simulate(id, email, true);
        smtp.setPort(0);
        delivery.deliver();
        var wallet = tickets.wallet(id, email);
        assertEquals("PENDING", wallet.mail().state());
        assertEquals(2, wallet.passes().size());
        try (var server = new java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"));
             var pool = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
            server.setSoTimeout(15000);
            smtp.setPort(server.getLocalPort());
            var received = pool.submit(() -> SmtpSink.receive(server));
            db.sql("UPDATE confirmation_mail SET next_try=now() WHERE reservation_id=?").param(id).update();
            delivery.deliver();
            var message = received.get(20, java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(email, message.getAllRecipients()[0].toString());
            assertEquals(wallet.mail().subject(), message.getSubject());
            assertTrue(message.getContent().toString().contains("/bookings?open=" + id));
            assertFalse(message.getContent().toString().contains(wallet.passes().getFirst().code()));
            assertEquals("SENT", tickets.wallet(id, email).mail().state());
            delivery.deliver();
            assertEquals(2, db.sql("SELECT attempts FROM confirmation_mail WHERE reservation_id=?")
                .param(id).query(Integer.class).single());
        }
    }

    @Test
    void endedShowsCannotAdmitOrDisplayActiveCodes() {
        checkout.start(id, email, "");
        checkout.sync(id, email);
        String code = tickets.wallet(id, email).passes().getFirst().code();
        db.sql("UPDATE shows SET starts_at=now()-interval '2 days' WHERE id=?").param(show).update();
        assertEquals("ENDED", tickets.scan(show, code, email).status());
        assertNull(tickets.wallet(id, email).passes().getFirst().code());
    }

    @Test
    void simulatorSupportsRetriesAndCancellationOnlyBeforeShowtime() {
        var local = new CheckoutService(db, bookings, tx, new Razorpay(json, "", "", "", "", true), delivery);
        local.start(id, email, "");
        assertEquals("FAILED", local.simulate(id, email, false).state());
        assertEquals("PAID", local.simulate(id, email, true).state());
        db.sql("UPDATE shows SET starts_at=now()-interval '1 second' WHERE id=?").param(show).update();
        fails(409, () -> local.cancel(id, email));
    }
}
