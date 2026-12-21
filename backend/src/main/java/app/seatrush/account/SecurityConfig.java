package app.seatrush.account;

import java.util.Locale;
import java.security.MessageDigest;
import static java.nio.charset.StandardCharsets.UTF_8;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.http.HttpMethod;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
class SecurityConfig {
    @Bean
    PasswordEncoder passwordEncoder() {
        return Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8();
    }

    @Bean
    UserDetailsService users(JdbcClient db) {
        return email -> db.sql("SELECT email, password_hash FROM accounts WHERE email = ?")
            .param(email.strip().toLowerCase(Locale.ROOT))
            .query((rs, row) -> User.withUsername(rs.getString("email"))
                .password(rs.getString("password_hash")).roles("CUSTOMER").build())
            .optional().orElseThrow(() -> new UsernameNotFoundException("Unknown account"));
    }

    @Bean
    SecurityFilterChain security(HttpSecurity http, @Value("${SEATRUSH_ADMIN_KEY:}") String adminKey,
                                 @Value("${SEATRUSH_GATE_KEY:}") String gateKey) throws Exception {
        return http
            .csrf(csrf -> csrf.ignoringRequestMatchers("/api/payments/webhook"))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(HttpMethod.POST, "/api/payments/webhook").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/guide").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/shows/*/inventory", "/api/shows/*/stream").permitAll()
                .requestMatchers("/api/session", "/api/accounts", "/api/shows", "/api/cities", "/actuator/health", "/error").permitAll()
                .requestMatchers("/api/admin/**").access((authentication, context) -> {
                    String candidate = context.getRequest().getHeader("X-Admin-Key");
                    boolean signedIn = authentication.get().getAuthorities().stream()
                        .anyMatch(a -> "ROLE_CUSTOMER".equals(a.getAuthority()));
                    return new AuthorizationDecision(signedIn && candidate != null
                        && !adminKey.isBlank() && adminKey.length() >= 32 && !adminKey.equals(gateKey)
                        && MessageDigest.isEqual(adminKey.getBytes(UTF_8), candidate.getBytes(UTF_8)));
                })
                .anyRequest().authenticated())
            .requestCache(cache -> cache.disable())
            .exceptionHandling(errors -> errors.authenticationEntryPoint((req, res, ex) -> res.setStatus(401)))
            .formLogin(login -> login.loginProcessingUrl("/api/login")
                .usernameParameter("email")
                .successHandler((req, res, user) -> res.setStatus(204))
                .failureHandler((req, res, ex) -> res.setStatus(401))
                .permitAll())
            .logout(logout -> logout.logoutUrl("/api/logout")
                .logoutSuccessHandler((req, res, user) -> res.setStatus(204)))
            .build();
    }
}
