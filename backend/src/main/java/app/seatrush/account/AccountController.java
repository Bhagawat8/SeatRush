package app.seatrush.account;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.security.Principal;
import java.util.List;
import java.util.Locale;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
class AccountController {
    private final JdbcClient db;
    private final PasswordEncoder encoder;

    private final IdentityService identity;
    AccountController(JdbcClient db, PasswordEncoder encoder, IdentityService identity) {
        this.identity = identity;
        this.db = db;
        this.encoder = encoder;
    }

    record Registration(@Email @NotBlank @Size(max = 254) String email,
                        @NotBlank @Size(min = 12, max = 128) String password) {
        @Override public String toString() { return "Registration[redacted]"; }
    }
    record Session(String email, String csrf, List<String> saved, String name, String phone, boolean verified,
                   boolean demo, String role, boolean google, boolean mail) {}

    @GetMapping("/session")
    Session session(Principal user, CsrfToken token) {
        if (user == null) return new Session(null, token.getToken(), List.of(), "", "", false, false, "", identity.googleEnabled(), identity.mailEnabled());
        var saved = db.sql("""
                SELECT event_slug FROM saved_events s JOIN accounts a ON s.account_id = a.id
                WHERE a.email = ? ORDER BY s.event_slug
                """).param(user.getName()).query(String.class).list();
        return db.sql("SELECT display_name, phone, verified, demo, role FROM accounts WHERE email=? AND NOT disabled")
            .param(user.getName()).query((r,n) -> new Session(user.getName(),token.getToken(),saved,r.getString(1),r.getString(2),
                r.getBoolean(3),r.getBoolean(4),r.getString(5),identity.googleEnabled(),identity.mailEnabled())).optional()
            .orElseGet(() -> session(null, token));
    }

    // Default validation warnings include the submitted field values.
    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
    ResponseEntity<Void> invalidRegistration() {
        return ResponseEntity.badRequest().build();
    }

    @PostMapping("/accounts")
    ResponseEntity<Void> register(@Valid @RequestBody Registration form) {
        if (form.email().toLowerCase(Locale.ROOT).endsWith(".invalid")) return ResponseEntity.badRequest().build();
        int created = db.sql("""
                INSERT INTO accounts(email, password_hash) VALUES (?, ?)
                ON CONFLICT (email) DO NOTHING
                """).params(form.email().toLowerCase(Locale.ROOT), encoder.encode(form.password())).update();
        return ResponseEntity.status(created == 1 ? 201 : 409).build();
    }

    @PutMapping("/saved/{slug}")
    ResponseEntity<Void> save(@PathVariable String slug, Principal user) {
        int count = db.sql("""
                INSERT INTO saved_events (account_id, event_slug)
                SELECT a.id, e.slug FROM accounts a CROSS JOIN events e WHERE a.email = ? AND e.slug = ?
                ON CONFLICT (account_id, event_slug) DO UPDATE SET event_slug = excluded.event_slug
                """).params(user.getName(), slug).update();
        return ResponseEntity.status(count == 0 ? 404 : 204).build();
    }

    @DeleteMapping("/saved/{slug}")
    ResponseEntity<Void> remove(@PathVariable String slug, Principal user) {
        db.sql("""
                DELETE FROM saved_events WHERE account_id = (SELECT id FROM accounts WHERE email = ?)
                AND event_slug = ?
                """).params(user.getName(), slug).update();
        return ResponseEntity.noContent().build();
    }
}
