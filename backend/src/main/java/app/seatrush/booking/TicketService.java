package app.seatrush.booking;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.NOT_FOUND;

@Service
class TicketService {
    record Pass(String label, String tier, String code, OffsetDateTime admittedAt, boolean ended) {}
    record Wallet(List<Pass> passes, TicketDelivery.Mail mail) {}
    record Show(long id, String title, String venue, String city, OffsetDateTime startsAt, int admitted, int total) {}
    record Result(String status, String label, OffsetDateTime admittedAt) {}
    private record Entry(UUID reservationId, long showId, String state) {}
    private record Item(String label, OffsetDateTime admittedAt, boolean ended, boolean early) {}

    private final JdbcClient db;
    private final boolean demo;

    TicketService(JdbcClient db, Environment env) {
        this.db = db;
        this.demo = env.matchesProfiles("demo", "showcase");
    }

    Wallet wallet(UUID id, String owner) {
        var passes = db.sql("""
                SELECT i.label, i.tier,
                    CASE WHEN t.admitted_at IS NULL AND s.starts_at + e.duration_minutes*interval '1 minute' > now()
                         THEN t.code END AS code, t.admitted_at,
                    s.starts_at + e.duration_minutes*interval '1 minute' <= now() AS ended
                FROM tickets t JOIN checkouts c USING (reservation_id)
                JOIN reservations r ON r.id=t.reservation_id JOIN accounts a ON a.id=r.account_id
                JOIN inventory i ON i.show_id=r.show_id AND i.unit=t.unit
                JOIN shows s ON s.id=r.show_id JOIN events e ON e.slug=s.event_slug
                WHERE c.state='PAID' AND r.cancelled_at IS NULL AND a.email=? AND r.id=?
                ORDER BY t.unit
                """).params(owner, id).query(Pass.class).list();
        if (passes.isEmpty()) throw new ResponseStatusException(NOT_FOUND);
        var mail = db.sql("SELECT recipient, subject, body, state FROM confirmation_mail WHERE reservation_id=?")
            .param(id).query(TicketDelivery.Mail.class).optional();
        return new Wallet(passes, mail.orElse(null));
    }

    List<Show> shows() {
        return db.sql("""
                SELECT s.id, e.title, v.name AS venue, v.city, s.starts_at,
                       count(t.admitted_at) AS admitted, count(t.unit) AS total
                FROM shows s JOIN events e ON e.slug=s.event_slug JOIN venues v ON v.id=s.venue_id
                LEFT JOIN reservations r ON r.show_id=s.id AND r.cancelled_at IS NULL
                LEFT JOIN tickets t ON t.reservation_id=r.id
                WHERE e.visibility='LIVE' AND s.starts_at + e.duration_minutes*interval '1 minute' > now()
                GROUP BY s.id, e.title, v.id ORDER BY total DESC, s.starts_at, s.id
                """).query(Show.class).list();
    }

    @Transactional(timeout = 10)
    public Result scan(long show, String code, String staff) {
        if (code == null || !code.matches("SR1:[a-f0-9]{64}")) return deny("INVALID");
        // Cancellation takes the same checkout lock. Re-read admission after acquiring it.
        var entry = db.sql("""
                SELECT t.reservation_id, r.show_id, c.state FROM tickets t JOIN checkouts c USING (reservation_id)
                JOIN reservations r ON r.id=t.reservation_id WHERE t.code=? FOR UPDATE OF c
                """).param(code).query(Entry.class).optional();
        if (entry.isEmpty()) return deny("INVALID");
        var found = entry.get();
        if (found.showId() != show) return deny("WRONG_SHOW");
        if (!found.state().equals("PAID")) return deny("CANCELLED");
        var item = db.sql("""
                SELECT i.label, t.admitted_at,
                    clock_timestamp() >= s.starts_at + e.duration_minutes*interval '1 minute' AS ended,
                    clock_timestamp() < s.starts_at - interval '2 hours' AS early
                FROM tickets t JOIN inventory i ON i.show_id=? AND i.unit=t.unit
                JOIN shows s ON s.id=i.show_id JOIN events e ON e.slug=s.event_slug WHERE t.code=?
                """).params(show, code).query(Item.class).single();
        if (item.admittedAt() != null) return new Result("DUPLICATE", item.label(), item.admittedAt());
        if (item.ended()) return deny("ENDED");
        if (!demo && item.early()) return deny("TOO_EARLY");
        var time = db.sql("""
                UPDATE tickets SET admitted_at=clock_timestamp(), admitted_by=(SELECT id FROM accounts WHERE email=?)
                WHERE code=? AND admitted_at IS NULL RETURNING admitted_at
                """).params(staff, code).query(OffsetDateTime.class).single();
        return new Result("ADMITTED", item.label(), time);
    }

    private Result deny(String status) { return new Result(status, null, null); }
}
