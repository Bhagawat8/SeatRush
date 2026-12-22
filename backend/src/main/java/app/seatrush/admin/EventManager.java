package app.seatrush.admin;

import jakarta.validation.constraints.*;
import java.time.OffsetDateTime;
import java.util.Locale;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EventManager {
    record Details(@NotBlank @Size(max=80) @Pattern(regexp="[^\\p{Cntrl}]+") String title,
                   @NotNull @Pattern(regexp="Movies|Concerts|Sports|Theatre|Comedy|Workshops") String category,
                   @NotBlank @Size(max=600) String description,
                   @NotNull @Pattern(regexp="clay|cricket|festival|gig|live|mic|night|space|stage|cover-[0-9a-f-]{36}") String image,
                   @NotBlank @Size(max=48) String genre, @Min(10) @Max(720) int durationMinutes,
                   @NotBlank @Size(max=36) String audience, @NotNull @Size(max=900) String highlights) {}
    record Schedule(@Positive long venueId, @NotNull @Future OffsetDateTime startsAt,
                    @NotNull @Pattern(regexp="GENERAL|RESERVED") String admission,
                    @Min(1) @Max(2000) int capacity, @Min(1000) @Max(10000000) int pricePaise,
                    @NotBlank @Size(max=32) String language, @NotBlank @Size(max=40) String presentation) {}
    record Venue(@NotBlank @Size(max=80) String name, @NotBlank @Size(max=48) String city,
                 @NotBlank @Size(max=80) String area, @NotBlank @Size(max=40) String auditorium,
                 @Min(4) @Max(24) int width, @Min(0) int aisle) {}
    record Change(String slug, int revision) {}
    private record Current(String title, String category, int durationMinutes, String visibility, int revision) {}
    static class Conflict extends RuntimeException {
        Conflict(String message) { super(message); }
    }

    private final JdbcClient db;
    EventManager(JdbcClient db) { this.db = db; }

    private Current lock(String slug, int revision) {
        var current = db.sql("""
                SELECT title, category, duration_minutes, visibility, revision FROM events WHERE slug=? FOR UPDATE
                """).param(slug).query(Current.class).optional().orElseThrow(() -> new Conflict("Event not found."));
        if (current.revision != revision) throw new Conflict("Another admin changed this event. Reopen it to continue.");
        return current;
    }

    private Change recordChange(String slug, String actor, String action) {
        db.sql("""
                INSERT INTO admin_changes(actor, slug, action) SELECT id, ?, ? FROM accounts WHERE email=?
                """).params(slug, action, actor).update();
        int revision = db.sql("UPDATE events SET revision=revision+1 WHERE slug=? RETURNING revision")
            .param(slug).query(Integer.class).single();
        return new Change(slug, revision);
    }

    @Transactional
    public Change create(Details input, String actor) {
        String base = input.title.strip().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-")
            .replaceAll("^-|-$", "");
        String slug = (base.isEmpty() ? "event" : base.substring(0, Math.min(60, base.length())))
            + "-" + UUID.randomUUID().toString().substring(0, 12);
        db.sql("""
                INSERT INTO events(slug, title, category, description, image, genre, duration_minutes, audience,
                    highlights, visibility) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'DRAFT')
                """).params(slug, input.title.strip(), input.category, input.description.strip(), input.image,
                    input.genre.strip(), input.durationMinutes, input.audience.strip(), input.highlights.strip()).update();
        return recordChange(slug, actor, "Created draft");
    }

    @Transactional
    public Change edit(String slug, int revision, Details input, String actor) {
        var current = lock(slug, revision);
        if (input.durationMinutes != current.durationMinutes &&
                db.sql("SELECT EXISTS (SELECT 1 FROM shows WHERE event_slug=?)").param(slug).query(Boolean.class).single()) {
            throw new Conflict("Duration is locked once a show is scheduled.");
        }
        if ((!current.title.equals(input.title.strip()) || !current.category.equals(input.category)) &&
                db.sql("""
                    SELECT EXISTS (SELECT 1 FROM shows s JOIN reservations r ON r.show_id=s.id WHERE s.event_slug=?)
                    """).param(slug).query(Boolean.class).single()) {
            throw new Conflict("A booking exists. Keep the original title and category.");
        }
        db.sql("""
                UPDATE events SET title=?, category=?, description=?, image=?, genre=?, duration_minutes=?,
                    audience=?, highlights=? WHERE slug=?
                """).params(input.title.strip(), input.category, input.description.strip(), input.image,
                    input.genre.strip(), input.durationMinutes, input.audience.strip(), input.highlights.strip(), slug).update();
        return recordChange(slug, actor, "Edited details");
    }

    @Transactional
    public Change publish(String slug, int revision, boolean live, String actor) {
        lock(slug, revision);
        if (live && !db.sql("""
                SELECT EXISTS (SELECT 1 FROM shows WHERE event_slug=? AND starts_at > clock_timestamp())
                """).param(slug).query(Boolean.class).single()) {
            throw new Conflict("Schedule a future show before publishing.");
        }
        if (!live && db.sql("""
                SELECT EXISTS (SELECT 1 FROM shows s JOIN events e ON s.event_slug=e.slug
                    JOIN reservations r ON r.show_id=s.id
                    WHERE s.event_slug=? AND s.starts_at + e.duration_minutes*interval '1 minute' > now()
                    AND r.cancelled_at IS NULL AND r.released_at IS NULL
                    AND (r.confirmed_at IS NOT NULL OR r.expires_at > clock_timestamp()))
                """).param(slug).query(Boolean.class).single()) {
            throw new Conflict("Active holds or tickets prevent archiving this event.");
        }
        db.sql("UPDATE events SET visibility=? WHERE slug=?").params(live ? "LIVE" : "ARCHIVED", slug).update();
        return recordChange(slug, actor, live ? "Published" : "Archived");
    }

    String addVenue(Venue v) {
        if (v.aisle >= v.width) throw new Conflict("Place the aisle inside the row or use 0 for no aisle.");
        return db.sql("""
            INSERT INTO venues(name, city, area, row_width, aisle_after) VALUES (?,?,?,?,?)
            ON CONFLICT(city,name) DO NOTHING RETURNING id
            """).params(v.name.strip()+" · "+v.auditorium.strip(), v.city.strip(), v.area.strip(), v.width, v.aisle)
            .query(Long.class).optional().orElseThrow(()->new Conflict("This auditorium already exists.")).toString();
    }

    @Transactional
    public Change series(String slug, int revision, Schedule input, int days, String actor) {
        if (days < 1 || days > 14) throw new Conflict("Choose between 1 and 14 days.");
        Change change = new Change(slug,revision);
        for (int day=0; day<days; day++) {
            var slot = new Schedule(input.venueId,input.startsAt.plusDays(day),input.admission,input.capacity,
                input.pricePaise,input.language,input.presentation);
            change = schedule(slug,change.revision,slot,actor);
        }
        return change;
    }

    @Transactional
    public Change schedule(String slug, int revision, Schedule input, String actor) {
        var event = lock(slug, revision);

        // Serialize venue checks even when different admins schedule different events.
        if (db.sql("SELECT id FROM venues WHERE id=? FOR UPDATE").param(input.venueId)
                .query(Long.class).optional().isEmpty()) throw new Conflict("Select a valid venue.");
        if (db.sql("""
                SELECT EXISTS (SELECT 1 FROM shows s JOIN events e ON e.slug=s.event_slug
                    WHERE s.venue_id=? AND s.starts_at < ?
                    AND s.starts_at + (e.duration_minutes+20) * interval '1 minute' > ?)
                """).params(input.venueId, input.startsAt.plusMinutes(event.durationMinutes+20), input.startsAt)
                .query(Boolean.class).single()) throw new Conflict("Allow 20 minutes between shows in this auditorium.");
        long id = db.sql("""
                INSERT INTO shows(event_slug, venue_id, starts_at, admission, price_paise, language, presentation, managed)
                VALUES (?, ?, ?, ?, ?, ?, ?, true) RETURNING id
                """).params(slug, input.venueId, input.startsAt, input.admission, input.pricePaise, input.language.strip(),
                    input.presentation.strip()).query(Long.class).single();
        db.sql("SELECT build_inventory(?, ?, row_width, aisle_after, 0) FROM venues WHERE id=?")
            .params(id, input.capacity, input.venueId).query((rs, n) -> true).single();
        return recordChange(slug, actor, "Scheduled show " + id);
    }

    @Transactional
    public Change remove(String slug, int revision, long id, String actor) {
        lock(slug, revision);
        int deleted = db.sql("""
                DELETE FROM shows s WHERE s.id=? AND s.event_slug=? AND s.starts_at > clock_timestamp()
                    AND NOT EXISTS (SELECT 1 FROM reservations WHERE show_id=s.id)
                """).params(id, slug).update();
        if (deleted != 1) throw new Conflict("Only future shows without reservation history can be removed.");
        db.sql("""
                UPDATE events SET visibility='DRAFT' WHERE slug=? AND visibility='LIVE'
                    AND NOT EXISTS (SELECT 1 FROM shows WHERE event_slug=? AND starts_at > now())
                    AND NOT EXISTS (SELECT 1 FROM shows s WHERE s.event_slug=events.slug
                                    AND s.starts_at + events.duration_minutes * interval '1 minute' > now())
                """).params(slug, slug).update();
        return recordChange(slug, actor, "Removed show " + id);
    }
}
