package app.seatrush.guide;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Component
public class GuideCatalogue {
    static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

    record Show(long id, String slug, String title, String category, String genre, String description,
                String highlights, String audience, String image, String venue, String area, String city, String language,
                String presentation, String admission, OffsetDateTime startsAt) {
        String document() {
            return String.join(". ", title, category, genre, description, highlights);
        }
    }
    record Unit(int unit, String label, int price, boolean aisleBefore, int centerOffset) {
        Unit(int unit, String label, int price) { this(unit, label, price, false, 0); }
    }
    record Stock(List<Show> shows, Map<Long,List<Unit>> seats, Set<String> interests, LocalDate today) {}

    private final JdbcClient db;
    GuideCatalogue(JdbcClient db) { this.db = db; }

    // Release the database connection before running the embedding model.
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Stock load(String email) {
        var today = db.sql("SELECT (now() AT TIME ZONE 'Asia/Kolkata')::date").query(LocalDate.class).single();
        var shows = db.sql("""
                SELECT s.id, e.slug, e.title, e.category, e.genre, e.description, e.highlights, e.audience, e.image,
                       v.name AS venue, v.area, v.city, s.language, s.presentation, s.admission, s.starts_at
                FROM shows s JOIN events e ON e.slug=s.event_slug JOIN venues v ON v.id=s.venue_id
                WHERE e.visibility='LIVE' AND s.starts_at > now() AND s.starts_at < now()+interval '30 days'
                ORDER BY s.starts_at, s.id
                """).query(Show.class).list();
        var interests = email == null ? Set.<String>of() : db.sql("""
                SELECT f.event_slug FROM saved_events f JOIN accounts a ON a.id=f.account_id WHERE a.email=:email
                UNION
                SELECT s.event_slug FROM reservations r JOIN accounts a ON a.id=r.account_id
                JOIN shows s ON s.id=r.show_id JOIN checkouts c ON c.reservation_id=r.id
                WHERE a.email=:email AND c.state='PAID' AND r.cancelled_at IS NULL
                """).param("email", email).query(String.class).set();
        var seats = new HashMap<Long,List<Unit>>();
        db.sql("""
                SELECT i.show_id, i.unit, i.label, i.price_paise, i.aisle_before, i.center_offset
                FROM inventory i JOIN shows s ON s.id=i.show_id JOIN events e ON e.slug=s.event_slug
                WHERE e.visibility='LIVE' AND s.starts_at > now() AND s.starts_at < now()+interval '30 days'
                    AND NOT i.demo_sold AND NOT i.accessible AND NOT EXISTS (SELECT 1 FROM reservation_items ri JOIN reservations r ON r.id=ri.reservation_id
                        WHERE ri.show_id=i.show_id AND ri.unit=i.unit AND ri.active
                            AND (r.confirmed_at IS NOT NULL OR r.expires_at>now()))
                ORDER BY i.show_id, i.unit
                """).query(rs -> {
                    seats.computeIfAbsent(rs.getLong(1), ignored -> new ArrayList<>())
                        .add(new Unit(rs.getInt(2), rs.getString(3), rs.getInt(4), rs.getBoolean(5), rs.getInt(6)));
                });
        return new Stock(shows, seats, interests, today);
    }
}
