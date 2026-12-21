package app.seatrush.booking;

import java.security.Principal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api")
class BookingController {
    private final BookingService bookings;
    private final BookingFeed feed;
    private final Environment environment;
    private final JdbcClient db;

    BookingController(BookingService bookings, BookingFeed feed, Environment environment, JdbcClient db) {
        this.bookings = bookings;
        this.feed = feed;
        this.environment = environment;
        this.db = db;
    }

    record Request(UUID requestId, List<Integer> units, int quantity) {}
    record Unit(int unit, String label, String tier, int pricePaise, String state, UUID mine, Instant expiresAt) {}
    record Inventory(List<Unit> units, Instant serverTime) {}

    @GetMapping("/shows/{show}/inventory")
    Inventory inventory(@PathVariable long show, Principal user) {
        var now = db.sql("SELECT clock_timestamp()").query((rs, n) -> rs.getTimestamp(1).toInstant()).single();
        var seats = db.sql("""
                SELECT i.unit, i.label, i.tier, i.price_paise,
                    CASE WHEN r.confirmed_at IS NOT NULL THEN 'BOOKED'
                         WHEN r.expires_at > statement_timestamp() THEN 'HELD'
                         ELSE 'AVAILABLE' END AS state,
                    CASE WHEN a.email = :email AND (r.confirmed_at IS NOT NULL
                         OR r.expires_at > statement_timestamp()) THEN r.id END AS mine,
                    CASE WHEN r.confirmed_at IS NULL AND r.expires_at > statement_timestamp()
                         THEN r.expires_at END AS expires_at
                FROM inventory i JOIN shows s ON s.id = i.show_id
                LEFT JOIN reservation_items ri ON ri.show_id = i.show_id AND ri.unit = i.unit AND ri.active
                LEFT JOIN reservations r ON r.id = ri.reservation_id
                LEFT JOIN accounts a ON a.id = r.account_id
                WHERE i.show_id = :show AND s.starts_at > statement_timestamp()
                ORDER BY i.unit
                """).param("show", show).param("email", user == null ? "" : user.getName())
            .query((rs, row) -> new Unit(rs.getInt("unit"), rs.getString("label"), rs.getString("tier"),
                rs.getInt("price_paise"), rs.getString("state"), rs.getObject("mine", UUID.class),
                rs.getTimestamp("expires_at") == null ? null : rs.getTimestamp("expires_at").toInstant())).list();
        if (seats.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return new Inventory(seats, now);
    }

    @GetMapping(value = "/shows/{show}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter stream(@PathVariable long show) {
        return feed.subscribe(show);
    }

    @PostMapping("/shows/{show}/holds")
    BookingService.Receipt hold(Principal user, @PathVariable long show, @RequestBody Request body) {
        return bookings.hold(user.getName(), show, body.requestId(), body.units(), body.quantity());
    }

    @DeleteMapping("/holds/{id}")
    BookingService.Receipt release(Principal user, @PathVariable UUID id) {
        return bookings.finish(user.getName(), id, false);
    }

    @PostMapping("/holds/{id}/confirm-demo")
    BookingService.Receipt confirm(Principal user, @PathVariable UUID id) {
        if (!environment.matchesProfiles("demo")) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return bookings.finish(user.getName(), id, true);
    }
}
