package app.seatrush.account;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.security.Principal;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
class ProfileController {
    private final JdbcClient db;
    private final IdentityService identity;
    private final PasswordEncoder passwords;
    private final String contact;
    ProfileController(JdbcClient db, IdentityService identity,PasswordEncoder passwords,@Value("${SEATRUSH_SUPPORT:}") String contact) {
        this.db=db; this.identity=identity; this.passwords=passwords; this.contact=contact;
    }
    record Profile(@NotNull @Size(max=80) String name,@NotNull @Pattern(regexp="[0-9 +()-]{0,20}") String phone) {}
    record Mail(@NotBlank @Email @Size(max=254) String email) {}
    record Redeem(@NotBlank @Size(max=100) String token, @NotBlank @Pattern(regexp="verify|reset") String purpose, String password) {
        public String toString() { return "[private]"; }
    }
    record Role(@Email @NotBlank String email,@NotNull @Pattern(regexp="STAFF|ORGANIZER|USER|ADMIN") String role) {}

    @GetMapping("/support")
    Map<String,String> support() { return Map.of("email",contact); }

    @PostMapping("/accounts/demo")
    void demo(HttpServletRequest req,HttpServletResponse res) { identity.demo(req,res); }

    @PutMapping("/accounts/profile")
    void profile(@Valid @RequestBody Profile profile,Principal user) {
        db.sql("UPDATE accounts SET display_name=?,phone=? WHERE email=? AND NOT demo")
          .params(profile.name.strip(),profile.phone.strip(),user.getName()).update();
    }
    @PostMapping("/accounts/recover")
    void recover(@Valid @RequestBody Mail body) { identity.send(body.email,"reset"); }
    @PostMapping("/accounts/verify")
    void verify(Principal user) { identity.send(user.getName(),"verify"); }
    @PostMapping("/accounts/complete")
    void complete(@Valid @RequestBody Redeem body) {identity.complete(body.token,body.password,body.purpose);}

    @PostMapping("/admin/roles")
    @Transactional
    void role(@Valid @RequestBody Role change,Principal actor) {
        String email=change.email.strip().toLowerCase(Locale.ROOT);
        if (actor.getName().equals(email) || db.sql("UPDATE accounts SET role=? WHERE email=? AND verified AND NOT disabled AND NOT demo AND email NOT LIKE '%.invalid'")
          .params(change.role,email).update()!=1) throw new IllegalArgumentException();
        db.sql("DELETE FROM spring_session WHERE principal_name=?").param(email).update();
    }

    @DeleteMapping("/accounts/profile")
    @Transactional
    void remove(Principal user,@RequestBody Map<String,String> body,HttpServletRequest req) {
        String email=user.getName();
        var hash=db.sql("SELECT password_hash FROM accounts WHERE email=? AND role='USER' FOR UPDATE").param(email)
            .query(String.class).optional().orElseThrow(IllegalArgumentException::new);
        if(!email.endsWith("@demo.seatrush.invalid") && !passwords.matches(body.getOrDefault("password",""),hash))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        long id=db.sql("SELECT id FROM accounts WHERE email=?").param(email).query(Long.class).single();
        if(db.sql("""
            SELECT EXISTS(SELECT FROM reservations r JOIN shows s ON s.id=r.show_id
              JOIN events e ON e.slug=s.event_slug LEFT JOIN checkouts c ON c.reservation_id=r.id
              WHERE r.account_id=? AND ((r.released_at IS NULL AND r.cancelled_at IS NULL AND
                (r.expires_at>now() OR (r.confirmed_at IS NOT NULL AND s.starts_at+e.duration_minutes*interval '1 minute'>now())))
                OR c.state IN ('REFUND_PENDING','REFUND_FAILED','VERIFYING')))
            """).param(id).query(Boolean.class).single()) throw new ResponseStatusException(HttpStatus.CONFLICT);
        db.sql("DELETE FROM saved_events WHERE account_id=?").param(id).update();
        db.sql("DELETE FROM account_links WHERE account_id=?").param(id).update();
        db.sql("DELETE FROM confirmation_mail WHERE reservation_id IN (SELECT id FROM reservations WHERE account_id=?)").param(id).update();
        db.sql("UPDATE accounts SET disabled=true,display_name='',phone='',email=?,password_hash='disabled',verified=false WHERE id=?")
          .params(UUID.randomUUID()+"@deleted.invalid",id).update();
        db.sql("DELETE FROM spring_session WHERE principal_name=?").param(email).update();
        req.getSession().invalidate();
    }
    @ExceptionHandler({IllegalArgumentException.class,org.springframework.web.bind.MethodArgumentNotValidException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    void invalid() {}
}
