package app.seatrush;

import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
    "spring.flyway.default-schema=seatrush_test",
    "spring.datasource.hikari.schema=seatrush_test"
})
@ActiveProfiles("demo")
@Transactional
class SeatRushApplicationTests {
    private MockMvc api;

    @Test
    void cityScheduleIncludesEveryTheatreAndFormat() throws Exception {
        api.perform(get("/api/cities")).andExpect(status().isOk())
            .andExpect(jsonPath("$").value(org.hamcrest.Matchers.hasItems("Pune", "Mumbai")));
        api.perform(get("/api/shows").param("city", "Pune").param("slug", "orbit"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[*].city").value(org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.is("Pune"))))
            .andExpect(jsonPath("$[*].slug").value(org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.is("orbit"))))
            .andExpect(jsonPath("$[*].venue").value(org.hamcrest.Matchers.hasItems("Vista Cinemas", "Orbit Cinemas", "Grand Pavilion")))
            .andExpect(jsonPath("$[*].presentation").value(org.hamcrest.Matchers.hasItems("2D", "3D", "IMAX 3D")))
            .andExpect(jsonPath("$[0].durationMinutes").value(134));
        api.perform(get("/api/shows").param("city", "Unknown")).andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void routesAndProbesHaveMinimalPublicAccess() throws Exception {
        for (String path : java.util.List.of("/", "/admin", "/bookings", "/gate", "/events/orbit")) {
            api.perform(get(path)).andExpect(forwardedUrl("/index.html"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(header().string("Content-Security-Policy", org.hamcrest.Matchers.containsString("frame-ancestors 'none'")));
        }
        for (String group : java.util.List.of("liveness", "readiness")) {
            api.perform(get("/actuator/health/" + group)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP")).andExpect(jsonPath("$.components").doesNotExist());
        }
        api.perform(get("/actuator/env").with(user("customer"))).andExpect(status().isForbidden());
        api.perform(get("/api/admin/overview").with(user("customer"))).andExpect(status().isForbidden());
        api.perform(get("/api/missing")).andExpect(status().isUnauthorized());
    }

    @BeforeEach
    void setup(@Autowired WebApplicationContext context) {
        api = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void publicCatalogAndSession() throws Exception {
        api.perform(get("/api/shows")).andExpect(status().isOk())
            .andExpect(jsonPath("$[0].pricePaise").isNumber());
        api.perform(get("/api/session")).andExpect(jsonPath("$.csrf").isString())
            .andExpect(jsonPath("$.saved").isEmpty());
    }

    @Test
    void requiresCsrfAndAuthentication() throws Exception {
        api.perform(post("/api/accounts")).andExpect(status().isForbidden());
        api.perform(post("/api/shows/1/holds").with(csrf())).andExpect(status().isUnauthorized());
        api.perform(post("/api/shows/1/holds").with(user("guest@example.test"))).andExpect(status().isForbidden());
        api.perform(get("/api/checkout")).andExpect(status().isUnauthorized());
        api.perform(get("/api/checkout/" + UUID.randomUUID() + "/tickets")).andExpect(status().isUnauthorized());
        api.perform(post("/api/gate/scan").with(csrf())).andExpect(status().isUnauthorized());
        api.perform(post("/api/gate/scan").with(user("guest@example.test"))).andExpect(status().isForbidden());
        api.perform(get("/api/gate/shows").with(user("guest@example.test").roles("USER"))).andExpect(status().isForbidden());
        var checkout = "/api/checkout/" + UUID.randomUUID();
        api.perform(post(checkout + "/verify").with(csrf())).andExpect(status().isUnauthorized());
        api.perform(post(checkout + "/cancel").with(user("guest@example.test"))).andExpect(status().isForbidden());
        api.perform(post("/api/payments/webhook").header("X-Razorpay-Signature", "invalid")
            .contentType("application/json").content("{}")).andExpect(status().isForbidden());
        api.perform(delete("/api/holds/" + UUID.randomUUID()).with(csrf())).andExpect(status().isUnauthorized());
        api.perform(put("/api/saved/orbit").with(csrf())).andExpect(status().isUnauthorized());
        api.perform(post("/api/accounts").with(csrf()).contentType("application/json")
            .content("{\"email\":\"invalid\",\"password\":\"short\"}")).andExpect(status().isBadRequest());
    }

    @Test
    void accountsAreUniqueAndSavesArePrivateAndIdempotent() throws Exception {
        String email = UUID.randomUUID() + "@example.test";
        String body = "{\"email\":\"" + email + "\",\"password\":\"test-passphrase\"}";
        api.perform(post("/api/accounts").with(csrf()).contentType("application/json").content(body))
            .andExpect(status().isCreated());
        api.perform(post("/api/accounts").with(csrf()).contentType("application/json").content(body))
            .andExpect(status().isConflict());
        api.perform(post("/api/login").with(csrf()).param("email", email).param("password", "wrong"))
            .andExpect(status().isUnauthorized());
        for (int i = 0; i < 2; i++) {
            api.perform(put("/api/saved/orbit").with(csrf()).with(user(email)))
                .andExpect(status().isNoContent());
        }
        api.perform(get("/api/session").with(user(email))).andExpect(jsonPath("$.saved.length()").value(1));
        api.perform(get("/api/session").with(user("other@example.test"))).andExpect(jsonPath("$.saved").isEmpty());
        api.perform(delete("/api/saved/orbit").with(csrf()).with(user(email))).andExpect(status().isNoContent());
        api.perform(get("/api/session").with(user(email))).andExpect(jsonPath("$.saved").isEmpty());
    }
}
