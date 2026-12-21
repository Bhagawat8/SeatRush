package app.seatrush.admin;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import app.seatrush.booking.BookingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
    "spring.flyway.default-schema=seatrush_test",
    "spring.datasource.hikari.schema=seatrush_test",
    "SEATRUSH_ADMIN_KEY=only-for-the-embedded-test-application",
    "SEATRUSH_GATE_KEY=different-key-for-the-embedded-scanner",
    "RAZORPAY_KEY_ID=", "RAZORPAY_KEY_SECRET="
})
@ActiveProfiles("demo")
@Transactional
class AdminTests {
    @Autowired JdbcClient db;
    @Autowired EventManager manager;
    @Autowired Dashboard dashboard;
    @Autowired BookingService bookings;
    MockMvc api;
    private final String email = UUID.randomUUID() + "@example.test";
    private final String admin = "only-for-the-embedded-test-application";
    private final String gate = "different-key-for-the-embedded-scanner";
    private final EventManager.Details details = new EventManager.Details("Quartet", "Concerts", "Strings",
        "gig", "Classical", 75, "All ages", "");
    private long venue;
    private final OffsetDateTime date = OffsetDateTime.now().plusDays(20);

    @BeforeEach
    void setup(@Autowired WebApplicationContext context) {
        api = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        db.sql("INSERT INTO accounts(email,password_hash) VALUES (?, 'disabled')").param(email).update();
        venue = db.sql("INSERT INTO venues(city,name) VALUES ('Pune','Test hall') RETURNING id").query(Long.class).single();
    }

    private EventManager.Schedule slot(OffsetDateTime when) {
        return new EventManager.Schedule(venue, when, "GENERAL", 42, 25000, "English", "Live");
    }

    private Dashboard.Slot show(String slug) {
        return dashboard.snapshot().shows().stream().filter(s -> s.slug().equals(slug)).findFirst().orElseThrow();
    }

    @Test
    void adminRequiresSignInSeparateKeyAndCsrf() throws Exception {
        String path = "/api/admin/overview";
        api.perform(get(path).header("X-Admin-Key", admin)).andExpect(status().isUnauthorized());
        api.perform(get(path).with(user(email).roles("CUSTOMER"))).andExpect(status().isForbidden());
        api.perform(get(path).with(user(email).roles("CUSTOMER")).header("X-Admin-Key", gate)).andExpect(status().isForbidden());
        api.perform(get(path).with(user(email).roles("CUSTOMER")).header("X-Admin-Key", admin))
            .andExpect(status().isOk()).andExpect(jsonPath("$.events").isArray());
        api.perform(post("/api/admin/events").with(user(email).roles("CUSTOMER")).header("X-Admin-Key", admin))
            .andExpect(status().isForbidden());
        api.perform(post("/api/admin/events").with(user(email).roles("CUSTOMER")).with(csrf()).header("X-Admin-Key", admin)
            .contentType("application/json").content("{}")).andExpect(status().isBadRequest());
    }

    @Test
    void draftsCannotBeViewedOrBookedAndPublicationRequiresInventory() throws Exception {
        var draft = manager.create(details, email);
        String slug = draft.slug();
        assertThrows(EventManager.Conflict.class, () -> manager.publish(slug, 1, true, email));
        var changed = manager.schedule(slug, 1, slot(date), email);
        var scheduled = show(slug);
        assertEquals(42, scheduled.capacity());
        api.perform(get("/api/shows").param("slug", slug)).andExpect(jsonPath("$").isEmpty());
        api.perform(get("/api/shows/" + scheduled.id() + "/inventory")).andExpect(status().isNotFound());
        assertThrows(ResponseStatusException.class,
            () -> bookings.hold(email, scheduled.id(), UUID.randomUUID(), List.of(), 1));
        manager.publish(slug, changed.revision(), true, email);
        api.perform(get("/api/shows").param("slug", slug)).andExpect(jsonPath("$[0].title").value("Quartet"));
        manager.remove(slug, 3, scheduled.id(), email);
        assertFalse(dashboard.snapshot().shows().stream().anyMatch(s -> s.slug().equals(slug)));
        assertEquals(4, db.sql("SELECT count(*) FROM admin_changes WHERE slug=?").param(slug).query(Integer.class).single());
    }

    @Test
    void staleWritesAndOverlappingVenueSlotsAreRejected() {
        var a = manager.create(details, email);
        var b = manager.create(details, email);
        manager.schedule(a.slug(), 1, slot(date), email);
        assertThrows(EventManager.Conflict.class, () -> manager.edit(a.slug(), 1, details, email));
        assertThrows(EventManager.Conflict.class, () -> manager.schedule(b.slug(), 1, slot(date.plusMinutes(74)), email));
        manager.schedule(b.slug(), 1, new EventManager.Schedule(venue, date.plusMinutes(75),
            "RESERVED", 80, 10000, "Hindi", "2D"), email);
        assertEquals(80, show(b.slug()).capacity());
        assertEquals(20000, db.sql("SELECT max(price_paise) FROM inventory WHERE show_id=?")
            .param(show(b.slug()).id()).query(Integer.class).single());
    }

    @Test
    void realCheckoutTracksHoldsDiscountsAndRefundsOnIndependentDates() throws Exception {
        var event = manager.create(details, email);
        String slug = event.slug();
        manager.schedule(slug, 1, slot(date), email);
        manager.publish(slug, 2, true, email);
        var id = show(slug).id();
        var hold = bookings.hold(email, id, UUID.randomUUID(), List.of(), 2);
        assertEquals(2, show(slug).held());
        assertThrows(EventManager.Conflict.class, () -> manager.publish(slug, 3, false, email));
        assertThrows(EventManager.Conflict.class, () -> manager.remove(slug, 3, id, email));
        String path = "/api/checkout/" + hold.id();
        api.perform(post(path).with(user(email).roles("CUSTOMER")).with(csrf()).contentType("application/json")
            .content("{\"coupon\":\"RUSH10\"}")).andExpect(status().isOk());
        api.perform(post(path + "/simulate").with(user(email).roles("CUSTOMER")).with(csrf()).contentType("application/json")
            .content("{\"success\":true}")).andExpect(status().isOk());
        assertEquals(2, show(slug).sold());
        assertEquals(0, show(slug).held());
        assertThrows(EventManager.Conflict.class, () -> manager.publish(slug, 3, false, email));
        db.sql("UPDATE checkouts SET paid_at=now()-interval '1 day' WHERE reservation_id=?").param(hold.id()).update();
        api.perform(post(path + "/cancel").with(user(email).roles("CUSTOMER")).with(csrf())).andExpect(status().isOk());
        var rows = dashboard.snapshot().cash().stream().filter(row -> row.slug().equals(slug)).toList();
        assertEquals(2, rows.size());
        assertEquals(45000, rows.getFirst().gross());
        assertEquals(1, rows.getFirst().orders());
        assertEquals(45000, rows.getLast().refunded());
        assertEquals(0, rows.getLast().gross());
        assertEquals(0, show(slug).sold());
        manager.publish(slug, 3, false, email);
        api.perform(get("/api/shows").param("slug", slug)).andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void scansAreCountedOnceAndExpiredHoldsStopCountingWithoutCleanup() throws Exception {
        String slug = manager.create(details, email).slug();
        manager.schedule(slug, 1, slot(date), email);
        manager.publish(slug, 2, true, email);
        long show = show(slug).id();
        var old = bookings.hold(email, show, UUID.randomUUID(), List.of(), 5);
        db.sql("UPDATE reservations SET expires_at=now()-interval '1 second' WHERE id=?").param(old.id()).update();
        assertEquals(0, show(slug).held());
        var hold = bookings.hold(email, show, UUID.randomUUID(), List.of(), 1);
        String path = "/api/checkout/" + hold.id();
        api.perform(post(path).with(user(email).roles("CUSTOMER")).with(csrf()).contentType("application/json").content("{}"))
            .andExpect(status().isOk());
        api.perform(post(path + "/simulate").with(user(email).roles("CUSTOMER")).with(csrf()).contentType("application/json")
            .content("{\"success\":true}")).andExpect(status().isOk());
        String token = db.sql("SELECT code FROM tickets WHERE reservation_id=?").param(hold.id())
            .query(String.class).single();
        for (int i = 0; i < 2; i++) {
            api.perform(post("/api/gate/scan").with(user(email).roles("CUSTOMER")).with(csrf()).header("X-Gate-Key", gate)
                .contentType("application/json").content("{\"showId\":" + show + ",\"code\":\"" + token + "\"}"))
                .andExpect(status().isOk());
        }
        assertEquals(1, show(slug).admitted());
        assertEquals(1, show(slug).sold());
    }
}
