package app.seatrush.catalog;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
class ShowController {
    private static final CacheControl CATALOG_CACHE = CacheControl.maxAge(Duration.ofSeconds(30))
        .cachePublic().staleWhileRevalidate(Duration.ofSeconds(60));
    private final JdbcClient db;

    ShowController(JdbcClient db) {
        this.db = db;
    }

    record Show(long id, String slug, String title, String category, String description,
                String image, String city, String venue, OffsetDateTime startsAt,
                String admission, int pricePaise, String genre, Integer durationMinutes,
                String audience, String highlights, String area, String language, String presentation) {}

    @GetMapping("/api/cities")
    ResponseEntity<List<String>> cities() {
        var cities = db.sql("""
                SELECT DISTINCT v.city FROM venues v JOIN shows s ON v.id = s.venue_id JOIN events e ON e.slug=s.event_slug
                WHERE e.visibility='LIVE' AND s.starts_at > now() AND s.starts_at < now() + interval '30 days'
                ORDER BY v.city
                """).query(String.class).list();
        return ResponseEntity.ok().cacheControl(CATALOG_CACHE).body(cities);
    }

    @GetMapping("/api/shows")
    ResponseEntity<List<Show>> upcoming(@RequestParam(defaultValue = "") String city,
                                        @RequestParam(defaultValue = "") String slug) {
        var shows = db.sql("""
                SELECT s.id, e.slug, e.title, e.category, e.description, e.image, v.city, v.name AS venue,
                       s.starts_at, s.admission, s.price_paise, e.genre, e.duration_minutes, e.audience,
                       e.highlights, v.area, s.language, s.presentation
                FROM shows s
                JOIN events e ON e.slug = s.event_slug
                JOIN venues v ON v.id = s.venue_id
                WHERE e.visibility='LIVE' AND s.starts_at > now() AND s.starts_at < now() + interval '30 days'
                  AND (:city = '' OR v.city = :city)
                  AND (:slug = '' OR e.slug = :slug)
                ORDER BY s.starts_at, s.id
                """).param("city", city).param("slug", slug).query(Show.class).list();
        return ResponseEntity.ok().cacheControl(CATALOG_CACHE).body(shows);
    }
}
