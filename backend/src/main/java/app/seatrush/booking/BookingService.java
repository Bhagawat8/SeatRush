package app.seatrush.booking;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import static org.springframework.http.HttpStatus.*;

@Service
public class BookingService {
    public record Receipt(UUID id, long showId, String state, Instant expiresAt, long totalPaise, List<Integer> units) {}

    private final JdbcClient db;
    private final ApplicationEventPublisher events;

    BookingService(JdbcClient db, ApplicationEventPublisher events) {
        this.db = db;
        this.events = events;
    }

    private long lockAccount(String email) {
        return db.sql("SELECT id FROM accounts WHERE email = ? FOR UPDATE")
            .param(email).query(Long.class).optional().orElseThrow(() -> new ResponseStatusException(UNAUTHORIZED));
    }

    private List<Integer> lockUnits(long show, List<Integer> units) {
        return db.sql("""
                SELECT unit FROM inventory WHERE NOT demo_sold AND show_id = :show AND unit IN (:units)
                ORDER BY unit FOR UPDATE
                """).param("show", show).param("units", units).query(Integer.class).list();
    }

    private List<Integer> allocateGeneral(long show, int count) {
        return db.sql("""
                SELECT i.unit FROM inventory i
                WHERE i.show_id = :show AND NOT i.demo_sold AND NOT EXISTS (
                    SELECT 1 FROM reservation_items ri JOIN reservations r ON r.id = ri.reservation_id
                    WHERE ri.show_id = :show AND ri.unit = i.unit AND ri.active
                      AND (r.confirmed_at IS NOT NULL OR r.expires_at > statement_timestamp()))
                ORDER BY i.unit LIMIT :count FOR UPDATE OF i SKIP LOCKED
                """).param("show", show).param("count", count).query(Integer.class).list();
    }

    @Transactional(timeout = 10)
    public Receipt hold(String email, long show, UUID request, List<Integer> requested, int quantity) {
        if (request == null || requested == null || requested.size() > 6 || quantity < 0 || quantity > 6
                || requested.stream().anyMatch(n -> n == null || n < 1)
                || requested.stream().distinct().count() != requested.size()) {
            throw new ResponseStatusException(BAD_REQUEST);
        }
        long owner = lockAccount(email);
        boolean general = db.sql("""
                SELECT s.admission = 'GENERAL' FROM shows s JOIN events e ON e.slug=s.event_slug
                WHERE s.id=? AND e.visibility='LIVE' AND s.starts_at > clock_timestamp()
                FOR SHARE OF e, s
                """)
            .param(show).query(Boolean.class).optional().orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
        if (general ? !requested.isEmpty() || quantity == 0 : requested.isEmpty() || quantity != 0) {
            throw new ResponseStatusException(BAD_REQUEST);
        }

        var previous = db.sql("SELECT id FROM reservations WHERE account_id = ? AND request_id = ?")
            .params(owner, request).query(UUID.class).optional();
        if (previous.isPresent()) {
            var prior = receipt(owner, previous.get());
            if (prior.showId() != show || (general ? prior.units().size() != quantity
                    : !prior.units().equals(requested.stream().sorted().toList()))) {
                throw new ResponseStatusException(CONFLICT);
            }
            return prior;
        }
        if (db.sql("""
                SELECT EXISTS (SELECT 1 FROM reservations WHERE account_id = ? AND show_id = ?
                AND confirmed_at IS NULL AND released_at IS NULL AND expires_at > clock_timestamp())
                """).params(owner, show).query(Boolean.class).single()) {
            throw new ResponseStatusException(CONFLICT);
        }

        var units = general ? allocateGeneral(show, quantity) : lockUnits(show, requested);
        int count = general ? quantity : requested.size();
        if (units.size() != count) throw new ResponseStatusException(general ? CONFLICT : BAD_REQUEST);

        // READ COMMITTED takes a new snapshot after waiting for the sorted row locks.
        db.sql("""
                UPDATE reservation_items ri SET active = false FROM reservations r
                WHERE ri.reservation_id = r.id AND ri.show_id = :show AND ri.unit IN (:units)
                  AND ri.active AND r.confirmed_at IS NULL AND r.expires_at <= clock_timestamp()
                """).param("show", show).param("units", units).update();

        UUID id = db.sql("""
                INSERT INTO reservations (show_id, account_id, request_id, expires_at)
                SELECT id, ?, ?, least(starts_at, clock_timestamp() + interval '5 minutes')
                FROM shows WHERE id = ? AND starts_at > clock_timestamp() RETURNING id
                """).params(owner, request, show).query(UUID.class).optional()
            .orElseThrow(() -> new ResponseStatusException(CONFLICT));
        int inserted = db.sql("""
                INSERT INTO reservation_items (show_id, unit, reservation_id, price_paise)
                SELECT show_id, unit, :id, price_paise FROM inventory
                WHERE show_id = :show AND unit IN (:units)
                ON CONFLICT (show_id, unit) WHERE active DO NOTHING
                """).param("id", id).param("show", show).param("units", units).update();
        // Roll back every insert, including uncontested seats in a mixed request.
        if (inserted != count) throw new ResponseStatusException(CONFLICT);
        events.publishEvent(new BookingFeed.Changed(show));
        return receipt(owner, id);
    }

    @Transactional(timeout = 10)
    public Receipt finish(String email, UUID id, boolean confirm) {
        var result = transition(email, id, confirm);
        if (result == null) throw new ResponseStatusException(CONFLICT);
        return result;
    }

    // Called inside the payment transaction so a lost hold can become a refund atomically.
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public boolean confirmPaid(String email, UUID id) {
        return transition(email, id, true) != null;
    }

    private Receipt transition(String email, UUID id, boolean confirm) {
        long owner = lockAccount(email);
        Receipt before = receipt(owner, id);
        if (before.state().equals(confirm ? "BOOKED" : "RELEASED")) return before;
        if (!before.state().equals("HELD")) return null;
        lockUnits(before.showId(), before.units());

        // Recheck time and ownership after waiting. Both the predicate and write use the same instant.
        int changed = db.sql("""
                WITH tick AS MATERIALIZED (SELECT clock_timestamp() AS ts)
                UPDATE reservations r SET
                    confirmed_at = CASE WHEN :confirm THEN tick.ts END,
                    released_at = CASE WHEN NOT :confirm THEN tick.ts END
                FROM tick, shows s
                WHERE r.id = :id AND s.id = r.show_id AND s.starts_at > tick.ts
                AND r.released_at IS NULL AND r.confirmed_at IS NULL AND r.expires_at > tick.ts
                AND (SELECT count(*) FROM reservation_items WHERE reservation_id = :id AND active) = :count
                """).param("confirm", confirm).param("id", id).param("count", before.units().size()).update();
        if (changed != 1) return null;
        if (!confirm) {
            db.sql("UPDATE reservation_items SET active = false WHERE reservation_id = ?").param(id).update();
        }
        events.publishEvent(new BookingFeed.Changed(before.showId()));
        return receipt(owner, id);
    }

    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void cancelPaid(String email, UUID id) {
        long owner = lockAccount(email);
        var booking = receipt(owner, id);
        lockUnits(booking.showId(), booking.units());
        int changed = db.sql("""
                UPDATE reservations r SET cancelled_at = clock_timestamp()
                FROM shows s WHERE r.id = ? AND s.id = r.show_id AND s.starts_at > clock_timestamp()
                  AND r.confirmed_at IS NOT NULL AND r.cancelled_at IS NULL
                """).param(id).update();
        if (changed != 1) throw new ResponseStatusException(CONFLICT);
        db.sql("UPDATE reservation_items SET active = false WHERE reservation_id = ?").param(id).update();
        events.publishEvent(new BookingFeed.Changed(booking.showId()));
    }

    private Receipt receipt(long owner, UUID id) {
        return db.sql("""
                SELECT r.id, r.show_id, r.expires_at, sum(ri.price_paise) AS total,
                    array_agg(ri.unit ORDER BY ri.unit) AS units,
                    CASE WHEN cancelled_at IS NOT NULL THEN 'CANCELLED'
                         WHEN confirmed_at IS NOT NULL THEN 'BOOKED'
                         WHEN released_at IS NOT NULL THEN 'RELEASED'
                         WHEN expires_at <= statement_timestamp() THEN 'EXPIRED' ELSE 'HELD' END AS state
                FROM reservations r JOIN reservation_items ri ON r.id = ri.reservation_id
                WHERE r.id = ? AND r.account_id = ? GROUP BY r.id
                """).params(id, owner).query((rs, row) -> new Receipt(id, rs.getLong("show_id"),
                    rs.getString("state"), rs.getTimestamp("expires_at").toInstant(), rs.getLong("total"),
                    List.of((Integer[]) rs.getArray("units").getArray()))).optional()
            .orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    }
}
