package app.seatrush.catalog;

import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class ShowController {
    private final JdbcClient db;

    ShowController(JdbcClient db) {
        this.db = db;
    }

    record Show(long id, String slug, String title, String category, String description,
                String image, String city, String venue, OffsetDateTime startsAt,
                String admission, int pricePaise) {}

    @GetMapping("/api/shows")
    List<Show> upcoming() {
        return db.sql("""
                SELECT s.id, e.slug, e.title, e.category, e.description, e.image, v.city, v.name AS venue,
                       s.starts_at, s.admission, s.price_paise
                FROM shows s
                JOIN events e ON e.slug = s.event_slug
                JOIN venues v ON v.id = s.venue_id
                WHERE s.starts_at > now()
                ORDER BY s.starts_at, s.id
                LIMIT 100
                """).query(Show.class).list();
    }
}
