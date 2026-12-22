package app.seatrush.booking;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.function.IntFunction;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
    "spring.flyway.default-schema=seatrush_test",
    "spring.datasource.hikari.schema=seatrush_test"
})
@ActiveProfiles("demo")
class BookingTests {
    @Autowired BookingService bookings;
    @Autowired JdbcClient db;
    @Autowired BookingController controller;
    @Autowired TicketService tickets;
    @Autowired TicketDelivery delivery;
    @Autowired org.springframework.transaction.support.TransactionTemplate tx;
    @Autowired tools.jackson.databind.ObjectMapper json;
    private final String prefix = UUID.randomUUID().toString();
    private long show;

    private String buyer(int i) { return prefix + "-" + i + "@example.test"; }

    @BeforeEach
    void prepare() {
        db.sql("""
                INSERT INTO accounts(email, password_hash)
                SELECT ? || '-' || n || '@example.test', 'disabled' FROM generate_series(1,24) AS n
                """).param(prefix).update();
        show = db.sql("SELECT id FROM shows WHERE admission='RESERVED' AND starts_at > now() ORDER BY id LIMIT 1")
            .query(Long.class).single();
    }

    @AfterEach
    void cleanup() {
        // Concurrent tests commit across connections. Limit cleanup to accounts from this invocation.
        db.sql("""
                DELETE FROM checkouts WHERE reservation_id IN
                (SELECT r.id FROM reservations r JOIN accounts a ON a.id=r.account_id WHERE a.email LIKE ?)
                """).param(prefix + "-%").update();
        db.sql("""
                DELETE FROM reservation_items WHERE reservation_id IN
                (SELECT r.id FROM reservations r JOIN accounts a ON a.id=r.account_id WHERE a.email LIKE ?)
                """).param(prefix + "-%").update();
        db.sql("DELETE FROM reservations WHERE account_id IN (SELECT id FROM accounts WHERE email LIKE ?)")
            .param(prefix + "-%").update();
        db.sql("DELETE FROM accounts WHERE email LIKE ?").param(prefix + "-%").update();
    }

    private BookingService.Receipt hold(int account, Integer... seats) {
        return bookings.hold(buyer(account), show, UUID.randomUUID(), List.of(seats), 0);
    }

    private void fails(int status, Runnable action) {
        var failure = assertThrows(ResponseStatusException.class, action::run);
        assertEquals(status, failure.getStatusCode().value());
    }

    private <T> List<T> race(int count, IntFunction<T> action) throws Exception {
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var start = new CyclicBarrier(count);
            var attempts = new ArrayList<Future<T>>();
            for (int i = 1; i <= count; i++) {
                int buyer = i;
                attempts.add(pool.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return action.apply(buyer);
                }));
            }
            var results = new ArrayList<T>();
            for (var task : attempts) results.add(task.get(30, TimeUnit.SECONDS));
            return results;
        }
    }

    @Test
    void onlyOneBuyerWinsAndRepeatedConfirmationIsSafe() throws Exception {
        var winners = race(24, i -> {
            try { hold(i, 7); return i; }
            catch (ResponseStatusException failure) {
                assertEquals(409, failure.getStatusCode().value());
                return 0;
            }
        }).stream().filter(i -> i != 0).toList();
        assertEquals(1, winners.size());
        String email = buyer(winners.getFirst());
        var chosen = controller.inventory(show, () -> email).units().get(6);
        assertEquals("HELD", chosen.state());
        assertNull(controller.inventory(show, null).units().get(6).mine());
        var confirmations = race(12, i -> bookings.finish(email, chosen.mine(), true));
        assertTrue(confirmations.stream().allMatch(r -> r.state().equals("BOOKED") && r.id().equals(chosen.mine())));
        assertEquals(1, db.sql("SELECT count(*) FROM reservation_items WHERE show_id=? AND unit=7 AND active")
            .param(show).query(Integer.class).single());
        fails(409, () -> bookings.finish(email, chosen.mine(), false));
        fails(409, () -> hold(1, 7));
    }

    @Test
    void contestedGroupRollsBackAndOnlyOwnerMayRelease() {
        var first = hold(1, 2);
        fails(409, () -> hold(2, 1, 2, 3));
        assertEquals(List.of(1, 3), hold(2, 3, 1).units());
        fails(404, () -> bookings.finish(buyer(2), first.id(), true));
        fails(404, () -> bookings.finish(buyer(2), first.id(), false));
        assertEquals("RELEASED", bookings.finish(buyer(1), first.id(), false).state());
        assertEquals("RELEASED", bookings.finish(buyer(1), first.id(), false).state());
        fails(409, () -> bookings.finish(buyer(1), first.id(), true));
        assertEquals("HELD", hold(3, 2).state());
    }

    @Test
    void expiryNeedsNoCleanupJobAndCannotReclaimNewOwnersSeat() {
        var first = hold(1, 12, 13);
        db.sql("UPDATE reservations SET expires_at=now()-interval '1 second' WHERE id=?").param(first.id()).update();
        assertEquals("AVAILABLE", controller.inventory(show, null).units().get(11).state());
        var next = hold(2, 12);
        fails(409, () -> bookings.finish(buyer(1), first.id(), true));
        fails(409, () -> bookings.finish(buyer(1), first.id(), false));
        assertEquals("BOOKED", bookings.finish(buyer(2), next.id(), true).state());
        assertEquals("HELD", hold(3, 13).state());
    }

    @Test
    void creationRetriesUseOneIdAndPriceComesFromInventory() throws Exception {
        UUID key = UUID.randomUUID();
        var results = race(8, i -> bookings.hold(buyer(1), show, key, List.of(61, 1), 0));
        assertEquals(1, results.stream().distinct().count());
        long base = db.sql("SELECT price_paise FROM shows WHERE id=?").param(show).query(Long.class).single();
        assertEquals(2 * base + 10000, results.getFirst().totalPaise());
        fails(409, () -> bookings.hold(buyer(1), show, key, List.of(2), 0));
        fails(409, () -> hold(1, 3));
        fails(400, () -> hold(2, 99));
        fails(400, () -> hold(2, 1, 1));
        fails(400, () -> hold(2, 1, 2, 3, 4, 5, 6, 7));
    }

    @Test
    void timedHoldBecomesAvailableWithoutAnyWrites() throws Exception {
        var hold = hold(1, 14);
        long seconds = db.sql("SELECT round(extract(epoch FROM expires_at - created_at)) FROM reservations WHERE id=?")
            .param(hold.id()).query(Long.class).single();
        assertEquals(300, seconds);
        db.sql("UPDATE reservations SET expires_at=clock_timestamp()+interval '1 second' WHERE id=?")
            .param(hold.id()).update();
        assertEquals("HELD", controller.inventory(show, null).units().get(13).state());
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(6);
        while (controller.inventory(show, null).units().get(13).state().equals("HELD")) {
            assertTrue(System.nanoTime() < deadline);
            Thread.sleep(100);
        }
        assertEquals("AVAILABLE", controller.inventory(show, null).units().get(13).state());
        fails(409, () -> bookings.finish(buyer(1), hold.id(), true));
    }

    private CheckoutService paid(UUID id) {
        var checkout = new CheckoutService(db, bookings, tx, new Razorpay(json, "", "", "", "", true), delivery);
        checkout.start(id, buyer(1), "");
        checkout.simulate(id, buyer(1), true);
        checkout.simulate(id, buyer(1), true);
        return checkout;
    }

    @Test
    void twentyFourGatesAdmitOnlyOnceAndSecondGuestCanEnterSeparately() throws Exception {
        var id = hold(1, 31, 32).id();
        fails(404, () -> tickets.wallet(id, buyer(1)));
        var checkout = paid(id);
        fails(404, () -> tickets.wallet(id, buyer(2)));
        var wallet = tickets.wallet(id, buyer(1));
        assertEquals(2, wallet.passes().size());
        String code = wallet.passes().getFirst().code();
        assertNotEquals(code, wallet.passes().getLast().code());
        assertEquals("PREVIEW", wallet.mail().state());
        assertFalse(wallet.mail().body().contains(code));
        assertEquals("WRONG_SHOW", tickets.scan(show + 1, code, buyer(2)).status());
        assertEquals("INVALID", tickets.scan(show, "SR1:" + "0".repeat(64), buyer(2)).status());
        var responses = race(24, i -> tickets.scan(show, code, buyer(i)));
        assertEquals(1, responses.stream().filter(r -> r.status().equals("ADMITTED")).count());
        assertEquals(23, responses.stream().filter(r -> r.status().equals("DUPLICATE")).count());
        assertEquals(1, responses.stream().map(TicketService.Result::admittedAt).distinct().count());
        assertNull(tickets.wallet(id, buyer(1)).passes().getFirst().code());
        assertFalse(checkout.history(buyer(1)).getFirst().cancellable());
        fails(409, () -> checkout.cancel(id, buyer(1)));
        assertEquals("ADMITTED", tickets.scan(show, wallet.passes().getLast().code(), buyer(2)).status());
    }

    @Test
    void cancellationAndAdmissionAreMutuallyExclusive() throws Exception {
        var id = hold(1, 48).id();
        var checkout = paid(id);
        var code = tickets.wallet(id, buyer(1)).passes().getFirst().code();
        var result = race(2, i -> {
            if (i == 1) return tickets.scan(show, code, buyer(2)).status();
            try { return checkout.cancel(id, buyer(1)).state(); }
            catch (ResponseStatusException e) {
                assertEquals(409, e.getStatusCode().value());
                return "BLOCKED";
            }
        });
        assertTrue(result.equals(List.of("ADMITTED", "BLOCKED"))
            || result.equals(List.of("CANCELLED", "REFUNDED")), result.toString());
    }

    @Test
    void cancelledGeneralAdmissionPassIsRejectedEvenAfterReallocation() {
        long ga = db.sql("SELECT id FROM shows WHERE admission='GENERAL' AND starts_at > now() LIMIT 1")
            .query(Long.class).single();
        var id = bookings.hold(buyer(1), ga, UUID.randomUUID(), List.of(), 2).id();
        var checkout = paid(id);
        var old = tickets.wallet(id, buyer(1)).passes();
        checkout.cancel(id, buyer(1));
        fails(404, () -> tickets.wallet(id, buyer(1)));
        bookings.hold(buyer(2), ga, UUID.randomUUID(), List.of(), 2);
        for (var pass : old) assertEquals("CANCELLED", tickets.scan(ga, pass.code(), buyer(3)).status());
    }

    @Test
    void generalAdmissionCannotExceedCapacity() {
        long workshop = db.sql("SELECT id FROM shows WHERE event_slug='clay' AND starts_at > now() LIMIT 1")
            .query(Long.class).single();
        int free = (int)controller.inventory(workshop, null).units().stream().filter(s -> s.state().equals("AVAILABLE")).count();
        assertTrue(free>0 && free<=24);
        for (int i = 1; free>0; i++) {
            int take = Math.min(free,6);
            free -= take;
            var block = bookings.hold(buyer(i), workshop, UUID.randomUUID(), List.of(), take);
            assertEquals(take, block.units().size());
            bookings.finish(buyer(i), block.id(), true);
        }
        fails(409, () -> bookings.hold(buyer(5), workshop, UUID.randomUUID(), List.of(), 1));
        fails(400, () -> bookings.hold(buyer(5), workshop, UUID.randomUUID(), List.of(2), 0));
        assertTrue(controller.inventory(workshop, null).units().stream().allMatch(s -> s.state().equals("BOOKED")));
    }
}
