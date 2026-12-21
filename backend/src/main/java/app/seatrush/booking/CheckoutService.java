package app.seatrush.booking;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import static org.springframework.http.HttpStatus.*;

@Service
class CheckoutService {
    record Order(UUID id, String mode, String orderId, long amount, long discount,
                 String state, String paymentId, String refundId, String reason,
                 String title, String venue, String city, String slug, String image, long showId,
                 OffsetDateTime startsAt, OffsetDateTime expiresAt, String seats,
                 boolean active, boolean cancellable) {}
    record Callback(String razorpay_order_id, String razorpay_payment_id, String razorpay_signature) {}
    private record Work(Order order, String email, UUID refundKey) {}

    private static final String SELECT = """
            SELECT r.id, c.mode, c.order_id, c.amount, c.discount, c.state, c.payment_id,
                   c.refund_id, c.reason, e.title, v.name AS venue, v.city, e.slug, e.image, r.show_id,
                   s.starts_at, r.expires_at,
                   (SELECT CASE WHEN s.admission='GENERAL' THEN count(*) || ' × General admission'
                           ELSE string_agg(i.label, ', ' ORDER BY i.unit) END
                    FROM reservation_items ri JOIN inventory i ON i.show_id=ri.show_id AND i.unit=ri.unit
                    WHERE ri.reservation_id=r.id) AS seats,
                   (r.expires_at > clock_timestamp() AND r.released_at IS NULL
                       AND r.confirmed_at IS NULL AND s.starts_at > clock_timestamp()) AS active,
                   (c.state='PAID' AND s.starts_at > clock_timestamp() AND NOT EXISTS
                        (SELECT 1 FROM tickets t WHERE t.reservation_id=r.id AND t.admitted_at IS NOT NULL)) AS cancellable
            FROM checkouts c JOIN reservations r ON r.id=c.reservation_id
            JOIN accounts a ON a.id=r.account_id JOIN shows s ON s.id=r.show_id
            JOIN events e ON e.slug=s.event_slug JOIN venues v ON v.id=s.venue_id
            """;

    private final JdbcClient db;
    private final BookingService bookings;
    private final TransactionTemplate tx;
    private final Razorpay gateway;

    private final TicketDelivery delivery;

    CheckoutService(JdbcClient db, BookingService bookings, TransactionTemplate tx, Razorpay gateway, TicketDelivery delivery) {
        this.delivery = delivery;
        this.db = db;
        this.bookings = bookings;
        this.tx = tx;
        this.gateway = gateway;
    }

    List<Order> history(String email) {
        return db.sql(SELECT + " WHERE a.email=? ORDER BY c.created_at DESC")
            .param(email).query(Order.class).list();
    }

    private Order read(UUID id, String email) {
        return db.sql(SELECT + " WHERE r.id=? AND a.email=?").params(id, email)
            .query(Order.class).optional().orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    }

    private Work work(UUID id, boolean lock) {
        String email = db.sql("""
                SELECT a.email FROM checkouts c JOIN reservations r ON r.id=c.reservation_id
                JOIN accounts a ON a.id=r.account_id WHERE c.reservation_id=?
                """ + (lock ? " FOR UPDATE OF c" : "")).param(id).query(String.class).single();
        var key = db.sql("SELECT refund_key FROM checkouts WHERE reservation_id=?").param(id).query(UUID.class).single();
        return new Work(read(id, email), email, key);
    }

    Order start(UUID id, String email, String coupon) {
        boolean promo = "RUSH10".equalsIgnoreCase(coupon);
        if (!promo && !coupon.isBlank()) throw new ResponseStatusException(BAD_REQUEST);
        UUID receipt = UUID.randomUUID();
        // Lease creation before the network request. Only the winning receipt can publish an order.
        int claimed = db.sql("""
                INSERT INTO checkouts(reservation_id, mode, state, amount, discount, receipt, next_check)
                SELECT r.id, :mode, 'CREATING', t.total-t.saving, t.saving, :receipt, now()+interval '20 seconds'
                FROM reservations r JOIN accounts a ON a.id=r.account_id
                CROSS JOIN LATERAL (
                    SELECT sum(price_paise) AS total, CASE WHEN :promo THEN sum(price_paise)/10 ELSE 0 END AS saving
                    FROM reservation_items WHERE reservation_id=r.id AND active
                ) t
                WHERE r.id=:id AND a.email=:email AND r.released_at IS NULL AND r.confirmed_at IS NULL
                    AND r.expires_at > clock_timestamp() AND t.total > 0
                ON CONFLICT (reservation_id) DO UPDATE SET receipt=excluded.receipt, next_check=excluded.next_check
                WHERE checkouts.state='CREATING' AND checkouts.next_check <= now() AND checkouts.mode=excluded.mode
                """).param("mode", gateway.mode()).param("receipt", receipt).param("promo", promo)
            .param("id", id).param("email", email).update();
        Order order = read(id, email);
        if (!order.mode.equals(gateway.mode())) throw new ResponseStatusException(CONFLICT);
        if (claimed == 0) {
            if (order.state.equals("CREATING")) throw new ResponseStatusException(CONFLICT);
            return order;
        }
        try {
            String providerId = gateway.order(receipt, order.amount);
            int saved = db.sql("""
                    UPDATE checkouts SET order_id=?, state='OPEN', next_check=now()+interval '30 seconds'
                    WHERE receipt=? AND state='CREATING'
                    """).params(providerId, receipt).update();
            if (saved != 1) throw new ResponseStatusException(CONFLICT);
        } catch (RuntimeException failure) {
            db.sql("UPDATE checkouts SET next_check=now() WHERE receipt=? AND state='CREATING'").param(receipt).update();
            throw failure;
        }
        return read(id, email);
    }

    Order verify(UUID id, String email, Callback response) {
        var order = read(id, email);
        if (!order.mode.equals("RAZORPAY_TEST") || order.orderId == null
                || !order.orderId.equals(response.razorpay_order_id())) throw new ResponseStatusException(BAD_REQUEST);
        var result = gateway.verify(order.orderId, order.amount, response.razorpay_payment_id(),
            response.razorpay_signature());
        return apply(id, result, false);
    }

    Order simulate(UUID id, String email, boolean success) {
        var order = read(id, email);
        if (!order.mode.equals("LOCAL") || !gateway.mode().equals("LOCAL") || order.orderId == null) {
            throw new ResponseStatusException(FORBIDDEN);
        }
        if (!order.active && order.paymentId == null) throw new ResponseStatusException(CONFLICT);
        return apply(id, new Razorpay.Payment("local_pay_" + id, success ? "PAID" : "FAILED"), false);
    }

    private Order apply(UUID id, Razorpay.Payment result, boolean allAttempts) {
        return tx.execute(status -> {
            Work w = work(id, true);
            Order order = w.order;
            if (order.paymentId != null || result == null) return order;
            // A failed callback for an older attempt must not hide a newer authorization.
            if ("PAID".equals(result.state())) {
                boolean booked = bookings.confirmPaid(w.email, id);
                db.sql("""
                        UPDATE checkouts SET state=?, payment_id=?, paid_at=clock_timestamp(),
                            reason=CASE WHEN ? THEN NULL ELSE 'LATE_CAPTURE' END, next_check=now()
                        WHERE reservation_id=?
                        """)
                    .params(booked ? "PAID" : "REFUND_PENDING", result.id(), booked, id).update();
                if (booked) delivery.issue(read(id, w.email), w.email);
            } else if (allAttempts || !order.state.equals("VERIFYING") || !result.state().equals("FAILED")) {
                db.sql("UPDATE checkouts SET state=? WHERE reservation_id=?").params(result.state(), id).update();
            }
            return read(id, w.email);
        });
    }

    Order cancel(UUID id, String email) {
        read(id, email);
        tx.executeWithoutResult(status -> {
            var order = work(id, true).order;
            if (order.state.startsWith("REFUND")) return;
            if (!order.cancellable) throw new ResponseStatusException(CONFLICT);
            bookings.cancelPaid(email, id);
            db.sql("UPDATE confirmation_mail SET state='SKIPPED' WHERE reservation_id=? AND state='PENDING'")
                .param(id).update();
            db.sql("""
                    UPDATE checkouts SET state='REFUND_PENDING', reason='CANCELLED', next_check=now()
                    WHERE reservation_id=?
                    """).param(id).update();
        });
        return sync(id, email);
    }

    Order retryRefund(UUID id, String email) {
        read(id, email);
        db.sql("""
                UPDATE checkouts SET state='REFUND_PENDING', refund_id=NULL, refund_key=gen_random_uuid(), next_check=now()
                WHERE reservation_id=? AND state='REFUND_FAILED'
                """).param(id).update();
        return sync(id, email);
    }

    Order sync(UUID id, String email) {
        var order = read(id, email);
        if (order.state.equals("REFUND_PENDING")) {
            try {
                issueRefund(work(id, false));
            } catch (ResponseStatusException unavailable) {
                if (unavailable.getStatusCode() != BAD_GATEWAY) throw unavailable;
                // Cancellation is committed. Retry the same refund key after an ambiguous response.
            }
        } else if (order.mode.equals("RAZORPAY_TEST") && order.paymentId == null && order.orderId != null) {
            apply(id, gateway.lookup(order.orderId, order.amount), true);
        }
        return read(id, email);
    }

    private void issueRefund(Work w) {
        Order order = w.order;
        if (!order.state.equals("REFUND_PENDING")) return;
        Razorpay.Refund refund = order.mode.equals("LOCAL")
            ? new Razorpay.Refund("local_refund_" + order.id, "REFUNDED")
            : gateway.refund(order.paymentId, order.amount, w.refundKey, order.refundId);
        db.sql("""
                UPDATE checkouts SET refund_id=?, state=?,
                    refunded_at=CASE WHEN ? THEN clock_timestamp() ELSE NULL END,
                    next_check=now()+interval '1 minute'
                WHERE reservation_id=? AND state='REFUND_PENDING' AND refund_key=?
                """).params(refund.id(), refund.state(), "REFUNDED".equals(refund.state()), order.id, w.refundKey).update();
    }

    void signal(byte[] body, String signature) {
        var payload = gateway.webhook(body, signature);
        // Webhooks only wake the worker. The server independently fetches authoritative data.
        String payment = payload.path("refund").path("entity").path("payment_id").asString("");
        String order = payload.path("payment").path("entity").path("order_id").asString("");
        db.sql("""
                UPDATE checkouts SET next_check=now()
                WHERE mode='RAZORPAY_TEST' AND (order_id=? OR payment_id=?)
                """).params(order, payment).update();
    }

    @Scheduled(fixedDelay = 10000, initialDelay = 10000)
    void recover() {
        var due = db.sql("""
                UPDATE checkouts SET next_check=now() + CASE WHEN created_at > now()-interval '10 minutes'
                    THEN interval '30 seconds' WHEN created_at > now()-interval '1 day'
                    THEN interval '15 minutes' ELSE interval '6 hours' END
                WHERE reservation_id IN (
                    SELECT reservation_id FROM checkouts WHERE next_check <= now()
                    AND (state='REFUND_PENDING' OR (mode='RAZORPAY_TEST' AND state IN ('OPEN','FAILED','VERIFYING')
                         AND created_at > now()-interval '7 days'))
                    ORDER BY next_check LIMIT 10 FOR UPDATE SKIP LOCKED
                ) RETURNING reservation_id
                """).query(UUID.class).list();
        for (UUID id : due) {
            try {
                sync(id, work(id, false).email);
            } catch (ResponseStatusException unavailable) {
                org.slf4j.LoggerFactory.getLogger(CheckoutService.class)
                    .warn("Checkout reconciliation deferred for {} ({})", id, unavailable.getStatusCode());
            }
        }
    }
}
