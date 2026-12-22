package app.seatrush.admin;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class Dashboard {
    record Event(String slug, String title, String category, String description, String image,
                 String genre, int durationMinutes, String audience, String highlights,
                 String visibility, int revision, boolean hasShows, boolean hasHistory) {}
    record Venue(long id, String name, String city) {}
    record Slot(long id, String slug, long venueId, OffsetDateTime startsAt, String admission,
                int pricePaise, String language, String presentation, int capacity, int sold,
                int held, int admitted, boolean removable) {}
    record Cash(LocalDate day, String slug, String city, String mode, long gross, long refunded,
                long pending, long orders) {}
    record Snapshot(OffsetDateTime asOf, LocalDate today, List<Event> events, List<Venue> venues,
                    List<Slot> shows, List<Cash> cash, ServiceMetrics service) {}

    private final JdbcClient db;

    private final io.micrometer.core.instrument.MeterRegistry registry;

    Dashboard(JdbcClient db, io.micrometer.core.instrument.MeterRegistry registry) {
        this.db = db;
        this.registry = registry;
    }

    // A sale must appear in the revenue and occupancy panels in the same refresh.
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Snapshot snapshot() {
        var now = db.sql("SELECT now()").query(OffsetDateTime.class).single();
        var today = now.atZoneSameInstant(java.time.ZoneId.of("Asia/Kolkata")).toLocalDate();
        var events = db.sql("""
                SELECT e.slug, title, category, description, image, genre, duration_minutes, audience,
                    highlights, visibility, revision,
                    EXISTS (SELECT 1 FROM shows WHERE event_slug=e.slug) AS has_shows,
                    EXISTS (SELECT 1 FROM shows s JOIN reservations r ON r.show_id=s.id
                            WHERE s.event_slug=e.slug) AS has_history
                FROM events e ORDER BY e.title, e.slug
                """).query(Event.class).list();
        var venues = db.sql("SELECT id, name, city FROM venues ORDER BY city, name").query(Venue.class).list();
        var shows = db.sql("""
                SELECT s.id, s.event_slug AS slug, s.venue_id, s.starts_at, s.admission, s.price_paise,
                    s.language, s.presentation, count(*) AS capacity, count(*) FILTER (WHERE i.demo_sold OR r.confirmed_at IS NOT NULL) AS sold,
                    count(*) FILTER (WHERE r.confirmed_at IS NULL AND r.expires_at > now()) AS held,
                    count(t.admitted_at) AS admitted,
                    s.starts_at > now() AND NOT EXISTS (SELECT 1 FROM reservations WHERE show_id=s.id) AS removable
                FROM shows s JOIN events e ON e.slug=s.event_slug JOIN inventory i ON i.show_id=s.id
                LEFT JOIN reservation_items ri ON ri.show_id=s.id AND ri.unit=i.unit AND ri.active
                LEFT JOIN reservations r ON r.id=ri.reservation_id
                LEFT JOIN tickets t ON t.reservation_id=r.id AND t.unit=i.unit
                WHERE s.starts_at + e.duration_minutes * interval '1 minute' > now()
                GROUP BY s.id ORDER BY s.starts_at, s.id
                """).query(Slot.class).list();

        // Payments are per order, never per seat. A refund can fall in a later period.
        var cash = db.sql("""
                WITH flow AS (
                    SELECT reservation_id, mode, paid_at AS posted,
                        CASE WHEN paid_at >= :since THEN amount ELSE 0 END AS gross, 0 AS refunded,
                        CASE WHEN state IN ('REFUND_PENDING','REFUND_FAILED') THEN amount ELSE 0 END AS pending,
                        CASE WHEN paid_at >= :since THEN 1 ELSE 0 END AS orders
                    FROM checkouts WHERE paid_at >= :since
                        OR (paid_at IS NOT NULL AND state IN ('REFUND_PENDING','REFUND_FAILED'))
                    UNION ALL
                    SELECT reservation_id, mode, refunded_at, 0, amount, 0, 0
                    FROM checkouts WHERE refunded_at >= :since AND state='REFUNDED'
                )
                SELECT (f.posted AT TIME ZONE 'Asia/Kolkata')::date AS day, s.event_slug AS slug, v.city, f.mode,
                    sum(f.gross) AS gross, sum(f.refunded) AS refunded, sum(f.pending) AS pending, sum(f.orders) AS orders
                FROM flow f JOIN reservations r ON r.id=f.reservation_id
                JOIN shows s ON s.id=r.show_id JOIN venues v ON v.id=s.venue_id
                GROUP BY 1,2,3,4 ORDER BY 1
                """).param("since", today.minusDays(29).atStartOfDay(java.time.ZoneId.of("Asia/Kolkata")).toOffsetDateTime())
            .query(Cash.class).list();
        return new Snapshot(now, today, events, venues, shows, cash, ServiceMetrics.read(registry));
    }
}
