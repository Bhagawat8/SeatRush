package app.seatrush.account;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static java.nio.charset.StandardCharsets.UTF_8;

@Service
class IdentityService implements ApplicationRunner {
    private final JdbcClient db;
    private final PasswordEncoder passwords;
    private final UserDetailsService users;
    private final Environment env;
    private final JavaMailSender mail;
    private final boolean google;
    private final SecureRandom random = new SecureRandom();
    private final ExecutorService sender = new ThreadPoolExecutor(0,1,30,TimeUnit.SECONDS,new ArrayBlockingQueue<>(32),
        Thread.ofPlatform().daemon().factory(),new ThreadPoolExecutor.DiscardPolicy());

    IdentityService(JdbcClient db, PasswordEncoder passwords, UserDetailsService users, Environment env,
            ObjectProvider<JavaMailSender> mail, ObjectProvider<ClientRegistrationRepository> clients) {
        this.db=db; this.passwords=passwords; this.users=users; this.env=env;
        this.mail=mail.getIfAvailable(); google=clients.getIfAvailable()!=null;
    }
    boolean googleEnabled() { return google; }
    boolean mailEnabled() { return mail!=null && !env.getProperty("SEATRUSH_MAIL_FROM","").isBlank(); }

    public void run(ApplicationArguments args) {
        if (!env.getProperty("SEATRUSH_TEST_STAFF",Boolean.class,false)) return;
        for (var role : new String[]{"ADMIN","STAFF"}) {
            String password=env.getProperty(role.equals("ADMIN")?"SEATRUSH_ADMIN_KEY":"SEATRUSH_GATE_KEY","");
            if (password.length()<32) throw new IllegalArgumentException("Test staff credentials missing");
            db.sql("""
                INSERT INTO accounts(email,password_hash,role,verified) VALUES (?,?,?,true)
                ON CONFLICT(email) DO UPDATE SET password_hash=excluded.password_hash WHERE accounts.role=excluded.role
                """).params(role.toLowerCase(Locale.ROOT)+"@staff.seatrush.invalid",passwords.encode(password),role).update();
        }
    }

    private void login(String email,HttpServletRequest req,HttpServletResponse res) {
        var user=users.loadUserByUsername(email);
        var session=req.getSession(false);
        if(session!=null) session.invalidate();
        var ctx=SecurityContextHolder.createEmptyContext();
        ctx.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(user.getUsername(),null,user.getAuthorities()));
        SecurityContextHolder.setContext(ctx);
        new HttpSessionSecurityContextRepository().saveContext(ctx,req,res);
    }

    void demo(HttpServletRequest req,HttpServletResponse res) {
        if (!env.matchesProfiles("demo","showcase")) throw new IllegalArgumentException();
        String email=UUID.randomUUID()+"@demo.seatrush.invalid";
        db.sql("INSERT INTO accounts(email,password_hash,demo,display_name) VALUES (?,?,true,'Demo guest')")
            .params(email,passwords.encode(UUID.randomUUID().toString())).update();
        login(email,req,res);
    }

    private String initialRole(String email) {
        return email.equalsIgnoreCase(env.getProperty("SEATRUSH_OWNER",""))?"ADMIN":"USER";
    }

    @Transactional
    public void google(String raw,HttpServletRequest req,HttpServletResponse res) {
        String email=raw.toLowerCase(Locale.ROOT);
        db.sql("""
            INSERT INTO accounts(email,password_hash,verified,role) VALUES (?,?,true,?)
            ON CONFLICT(email) DO NOTHING
            """).params(email,passwords.encode(UUID.randomUUID().toString()),initialRole(email)).update();
        if(!db.sql("SELECT verified AND NOT disabled FROM accounts WHERE email=?").param(email)
                .query(Boolean.class).optional().orElse(false)) throw new IllegalArgumentException();
        login(email,req,res);
    }

    private static byte[] digest(String token) {
        try { return MessageDigest.getInstance("SHA-256").digest(token.getBytes(UTF_8)); }
        catch(java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    void send(String raw,String purpose) {
        if(!mailEnabled()) return;
        String email=raw.strip().toLowerCase(Locale.ROOT);
        sender.execute(()->{
            String token=HexFormat.of().formatHex(random.generateSeed(32));
            int count=db.sql("""
                INSERT INTO account_links(account_id,purpose,digest,expires_at)
                SELECT id,?,?,now()+interval '20 minutes' FROM accounts
                WHERE email=? AND NOT demo AND NOT disabled AND email NOT LIKE '%.invalid'
                ON CONFLICT(account_id,purpose) DO UPDATE SET digest=excluded.digest, expires_at=excluded.expires_at
                WHERE account_links.expires_at < now()+interval '19 minutes'
                """).params(purpose,digest(token),email).update();
            if(count!=1) return;
            var message=new SimpleMailMessage();
            message.setTo(email); message.setFrom(env.getProperty("SEATRUSH_MAIL_FROM",""));
            message.setSubject(purpose.equals("verify")?"Verify your SeatRush email":"Reset your SeatRush password");
            message.setText("Open this one-time link within 20 minutes. Ignore this message if you did not request it.\n"+
                env.getProperty("SEATRUSH_ORIGIN","http://127.0.0.1:5173")+"/"+purpose+"#"+token);
            try { mail.send(message); }
            catch(org.springframework.mail.MailException failed) {
                org.slf4j.LoggerFactory.getLogger(IdentityService.class).warn("Account mail delivery failed");
            }
        });
    }

    @Transactional
    public void complete(String token,String password,String purpose) {
        if(!purpose.equals("verify") && !purpose.equals("reset")) throw new IllegalArgumentException();
        if(password==null || password.length()<12 || password.length()>128)
            throw new IllegalArgumentException();
        long id=db.sql("DELETE FROM account_links WHERE purpose=? AND digest=? AND expires_at>now() RETURNING account_id")
            .params(purpose,digest(token)).query(Long.class).optional().orElseThrow(IllegalArgumentException::new);
        String email=db.sql("SELECT email FROM accounts WHERE id=? AND NOT disabled FOR UPDATE")
            .param(id).query(String.class).optional().orElseThrow(IllegalArgumentException::new);
        if(purpose.equals("reset")) {
            db.sql("UPDATE accounts SET password_hash=? WHERE id=?").params(passwords.encode(password),id).update();
            db.sql("DELETE FROM account_links WHERE account_id=?").param(id).update();
        } else {
            if (!passwords.matches(password, db.sql("SELECT password_hash FROM accounts WHERE id=?")
                .param(id).query(String.class).single())) throw new IllegalArgumentException();
            db.sql("UPDATE accounts SET verified=true,role=CASE WHEN role='USER' THEN ? ELSE role END WHERE id=?")
                .params(initialRole(email),id).update();
        }
        db.sql("DELETE FROM spring_session WHERE principal_name=?").param(email).update();
    }
}
