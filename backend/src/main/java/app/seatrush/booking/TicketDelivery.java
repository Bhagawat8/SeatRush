package app.seatrush.booking;

import java.math.BigDecimal;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
class TicketDelivery {
    record Mail(String recipient, String subject, String body, String state) {}
    private record Job(UUID reservationId, String recipient, String subject, String body, int attempts) {}

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("EEE, d MMM yyyy · h:mm a", Locale.ENGLISH)
        .withZone(ZoneId.of("Asia/Kolkata"));
    private final JdbcClient db;
    private final JavaMailSender smtp;
    private final String from;
    private final String recipient;
    private final String origin;

    TicketDelivery(JdbcClient db, @Nullable JavaMailSender smtp,
                   @Value("${SEATRUSH_MAIL_FROM:}") String from,
                   @Value("${SEATRUSH_MAIL_TO:}") String recipient,
                   @Value("${SEATRUSH_ORIGIN:http://127.0.0.1:5173}") String origin) {
        this.db = db;
        this.smtp = smtp;
        this.from = from;
        this.recipient = recipient;
        this.origin = origin;
    }

    // Part of the transaction recording capture. Never contact SMTP while the seats are locked.
    void issue(CheckoutService.Order order, String email) {
        db.sql("""
                INSERT INTO tickets(reservation_id, unit)
                SELECT reservation_id, unit FROM reservation_items WHERE reservation_id=? AND active
                """).param(order.id()).update();
        String reference = order.id().toString().substring(0, 8).toUpperCase(Locale.ROOT);
        String body = """
                Your SeatRush test booking is confirmed.

                %s
                %s IST
                %s, %s
                Tickets · %s
                Paid · INR %s
                Reference · %s

                Sign in to open your tickets
                %s/bookings?open=%s

                Each guest needs their own code. Keep it private.
                You can cancel at least 2 hours before showtime if nobody has entered.

                Demo only · No real charges or venue access.
                """.formatted(order.title(), DATE.format(order.startsAt()), order.venue(), order.city(),
                    order.seats(), BigDecimal.valueOf(order.amount(), 2), reference, origin, order.id());
        db.sql("""
                INSERT INTO confirmation_mail(reservation_id, recipient, subject, body, state)
                VALUES (?, ?, ?, ?, ?)
                """).params(order.id(), email, "SeatRush | " + order.title() + " · " + reference,
                    body, enabled(email) ? "PENDING" : "PREVIEW").update();
    }

    private boolean enabled(String email) {
        // Registration does not verify email yet. Restrict delivery to an explicitly allowed test inbox.
        return smtp != null && !from.isBlank() && recipient.equalsIgnoreCase(email);
    }

    @Scheduled(fixedDelay = 5000)
    void deliver() {
        var job = db.sql("""
                UPDATE confirmation_mail SET next_try=now()+interval '2 minutes', attempts=attempts+1
                WHERE reservation_id=(
                    SELECT reservation_id FROM confirmation_mail
                    WHERE state='PENDING' AND next_try <= now()
                    ORDER BY next_try LIMIT 1 FOR UPDATE SKIP LOCKED
                ) RETURNING reservation_id, recipient, subject, body, attempts
                """).query(Job.class).optional();
        if (job.isEmpty()) return;
        Job item = job.get();
        String state = "SKIPPED";
        if (enabled(item.recipient())) {
            var mail = new SimpleMailMessage();
            mail.setFrom(from);
            mail.setTo(item.recipient());
            mail.setSubject(item.subject());
            mail.setText(item.body());
            try {
                smtp.send(mail);
                state = "SENT";
            } catch (org.springframework.mail.MailException failed) {
                state = item.attempts() >= 5 ? "FAILED" : "PENDING";
            }
        }
        db.sql("""
                UPDATE confirmation_mail SET state=?, sent_at=CASE WHEN ? THEN now() END,
                    next_try=now()+attempts*interval '1 minute'
                WHERE reservation_id=? AND state='PENDING' AND attempts=?
                """).params(state, state.equals("SENT"), item.reservationId(), item.attempts()).update();
    }
}
