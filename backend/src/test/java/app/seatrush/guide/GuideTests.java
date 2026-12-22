package app.seatrush.guide;

import java.util.*;
import java.time.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import static app.seatrush.guide.GuideCatalogue.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
    "spring.flyway.default-schema=seatrush_test",
    "spring.datasource.hikari.schema=seatrush_test"
})
@ActiveProfiles("demo")
@Transactional
class GuideTests {
    @Autowired GuideService guide;
    @Autowired GuideCatalogue catalogue;
    @Autowired JdbcClient db;
    @Autowired WebApplicationContext context;

    @Test
    void searchAndCancellationMayCoexistAndFollowUpsAreExplicit() {
        var stock = catalogue.load(null);
        var q = new GuideQuery("Pune");
        q.apply("Hindi movies for two under ₹600 total", stock);
        q.apply("under ₹400", stock);
        assertTrue(q.total);
        assertFalse(q.fits(40000));
        q.apply("under ₹400 per ticket", stock);
        assertFalse(q.total);
        q.apply("next Friday", stock);
        assertEquals(stock.today().with(java.time.temporal.TemporalAdjusters.next(DayOfWeek.MONDAY)).plusDays(4), q.first);
        assertFalse(guide.ask("Pune", List.of("refundable comedy shows"), null).picks().isEmpty());
        assertTrue(guide.ask("Pune", List.of("can I cancel tonight's show"), null).filters().contains("Night"));
        var group = new GuideQuery("Pune");
        group.quantity = 2;
        var reserved = stock.shows().stream().filter(s -> s.admission().equals("RESERVED")).findFirst().orElseThrow();
        assertNotNull(GuideService.seats(group, reserved, List.of(new Unit(10,"AA10",100), new Unit(11,"AA11",100)), ""));
        assertNull(GuideService.seats(group, reserved, List.of(new Unit(7,"AA7",100), new Unit(8,"AB1",100)), ""));
        assertNull(GuideService.seats(group, reserved, List.of(new Unit(7,"AA7",100), new Unit(8,"AA8",100,true,0)), ""));
    }

    @Test
    void realLocalModelUnderstandsParaphrases() {
        var result = guide.ask("Pune", List.of("I want to make something with my hands and learn a craft"), null);
        assertTrue(result.semantic(), "MiniLM must load during verification");
        assertEquals("clay", result.picks().getFirst().show().slug());
        var space = guide.ask("Pune", List.of("outer space adventure with astronauts"), null);
        assertEquals("orbit", space.picks().getFirst().show().slug());
    }

    @Test
    void specificTopicsAndSimilarTitlesStayRelevant() {
        assertTrue(guide.ask("Pune", List.of("football in Pune"), null).picks().isEmpty());
        assertTrue(guide.ask("Pune", List.of("jazz shows"), null).picks().isEmpty());
        var similar = guide.ask("Pune", List.of("more like Beyond Orbit"), null);
        assertEquals("night", similar.picks().getFirst().show().slug());
        var cricket = guide.ask("Pune", List.of("cricket tickets under 1k"), null);
        assertEquals("derby", cricket.picks().getFirst().show().slug());
        assertTrue(cricket.filters().contains("Under ₹1000 each"));
    }

    @Test
    void followUpsKeepPartyBudgetAndUseOneMatchingScreening() {
        var result = guide.ask("Mumbai", List.of("Hindi movies in Pune for two under ₹600 total", "After 6 pm"), null);
        assertFalse(result.picks().isEmpty());
        for (var pick : result.picks()) {
            assertEquals("Pune", pick.show().city());
            assertEquals("Hindi", pick.show().language());
            assertEquals(2, pick.quantity());
            assertTrue(pick.totalPaise() < 60000);
            assertEquals(pick.units().getFirst() + 1, pick.units().getLast());
            assertTrue(pick.show().startsAt().atZoneSameInstant(INDIA).toLocalTime().isAfter(LocalTime.of(18,0)));
        }
        assertTrue(guide.ask("Pune", List.of("Movies for two under ₹100 total"), null).picks().isEmpty());
        assertTrue(guide.ask("Pune", List.of("7 tickets"), null).picks().isEmpty());
    }

    @Test
    void generalAdmissionAndIndianCalendar() {
        var stock = catalogue.load(null);
        var picks = guide.suggest("Pune", List.of("3 tickets for a concert under Rs 1,000 each"), stock).picks();
        assertFalse(picks.isEmpty());
        for (var pick : picks) {
            assertEquals(3, pick.quantity());
            assertTrue(pick.units().isEmpty());
            assertTrue(pick.totalPaise() < 300000);
        }
        var q = new GuideQuery("Pune");
        q.apply("tomorrow evening", stock);
        assertEquals(stock.today().plusDays(1), q.first);
        q.apply("this weekend", stock);
        assertEquals(DayOfWeek.SATURDAY, q.first.getDayOfWeek());
        assertEquals(DayOfWeek.SUNDAY, q.last.getDayOfWeek());
    }

    @Test
    void neverBridgesRowsOrSoldSeatsAndFindsBestValidGroup() {
        var show = catalogue.load(null).shows().stream().filter(s -> s.admission().equals("RESERVED")).findFirst().orElseThrow();
        var q = new GuideQuery(show.city());
        q.quantity = 2;
        var free = List.of(new Unit(10,"A10",10000),new Unit(11,"B1",10000),new Unit(13,"B3",10000));
        assertNull(GuideService.seats(q, show, free, ""));
        assertNull(GuideService.seats(q, show, List.of(), ""));
        var stock = new ArrayList<>(free);
        stock.add(new Unit(14,"B4",10000));
        assertEquals(List.of("B3","B4"), GuideService.seats(q, show, stock, "").labels());
    }

    @Test
    void privatePreferencesDoNotLeakAndAdviceDoesNotBook() {
        String email = UUID.randomUUID() + "@example.test";
        db.sql("INSERT INTO accounts(email,password_hash) VALUES (?, 'disabled')").param(email).update();
        db.sql("INSERT INTO saved_events SELECT id, 'orbit' FROM accounts WHERE email=?").param(email).update();
        var mine = guide.ask("Pune", List.of(), email);
        assertTrue(mine.personalized());
        assertEquals("night", mine.picks().getFirst().show().slug());
        assertTrue(mine.picks().stream().noneMatch(p -> "orbit".equals(p.show().slug())));
        assertFalse(guide.ask("Pune", List.of(), null).personalized());
        assertTrue(guide.ask("Pune", List.of("cancel my booking"), email).bookings());
        guide.ask("Pune", List.of("book two cricket tickets"), email);
        assertEquals(0, db.sql("SELECT count(*) FROM reservations r JOIN accounts a ON a.id=r.account_id WHERE a.email=?")
            .param(email).query(Integer.class).single());
    }

    @Test
    void publicEndpointNeedsCsrfAndLimitsPromptSize() throws Exception {
        MockMvc api = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        api.perform(post("/api/guide")).andExpect(status().isForbidden());
        api.perform(post("/api/guide").with(csrf()).contentType("application/json")
            .content("{\"city\":\"Pune\",\"turns\":[\"English IMAX movies\"]}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.picks[0].show.slug").value("orbit"));
        api.perform(post("/api/guide").with(csrf()).contentType("application/json")
            .content("{\"city\":\"Pune\",\"turns\":[\"" + "a".repeat(241) + "\"]}")).andExpect(status().isBadRequest());
    }
}
