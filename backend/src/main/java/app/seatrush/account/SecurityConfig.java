package app.seatrush.account;

import java.util.Locale;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.header.writers.StaticHeadersWriter;
import org.springframework.http.HttpMethod;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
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
        return email -> db.sql("SELECT email, password_hash, role FROM accounts WHERE NOT disabled AND email = ?")
            .param(email.strip().toLowerCase(Locale.ROOT))
            .query((rs, row) -> User.withUsername(rs.getString("email"))
                .password(rs.getString("password_hash")).roles(rs.getString("role")).build())
            .optional().orElseThrow(() -> new UsernameNotFoundException("Unknown account"));
    }

    @Bean
    SecurityFilterChain security(HttpSecurity http, MeterRegistry registry, IdentityService identity,
                                 ObjectProvider<ClientRegistrationRepository> clients) throws Exception {
        if (clients.getIfAvailable() != null) {
            http.oauth2Login(oauth -> oauth.successHandler((req, res, auth) -> {
                try {
                    if (!(auth.getPrincipal() instanceof OidcUser user) || !Boolean.TRUE.equals(user.getEmailVerified()))
                        throw new IllegalArgumentException();
                    identity.google(user.getEmail(), req, res);
                    res.sendRedirect("/");
                } catch (IllegalArgumentException blocked) {
                    req.getSession().invalidate();
                    res.sendRedirect("/help?signin=blocked");
                }
            }));
        }
        return http
            .headers(headers -> headers
                .contentSecurityPolicy(policy -> policy.policyDirectives(
                    "default-src 'self'; base-uri 'none'; object-src 'none'; frame-ancestors 'none'; " +
                    "font-src 'self' data:; img-src 'self' data: blob:; style-src 'self' 'unsafe-inline'; " +
                    "script-src 'self' https://checkout.razorpay.com; frame-src https://*.razorpay.com; " +
                    "connect-src 'self' https://*.razorpay.com; form-action 'self'"))
                .addHeaderWriter(new StaticHeadersWriter("Referrer-Policy", "no-referrer"))
                .addHeaderWriter(new StaticHeadersWriter("Permissions-Policy", "camera=(self), microphone=(), geolocation=()")))
            .addFilterBefore(new RequestLimits(registry, java.time.Clock.systemUTC()), CsrfFilter.class)
            .csrf(csrf -> csrf.ignoringRequestMatchers("/api/payments/webhook"))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(HttpMethod.GET, "/", "/index.html", "/favicon.svg", "/assets/**", "/images/**",
                    "/events/*", "/events/*/", "/bookings", "/admin", "/gate",
                    "/actuator/health/liveness", "/actuator/health/readiness").permitAll()
                .requestMatchers("/actuator/health").permitAll()
                .requestMatchers("/actuator/**").denyAll()
                .requestMatchers(HttpMethod.POST, "/api/payments/webhook").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/guide").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/shows/*/inventory", "/api/shows/*/stream").permitAll()
                .requestMatchers("/api/session", "/api/accounts", "/api/accounts/demo", "/api/accounts/recover", "/api/accounts/complete", "/api/support", "/api/shows", "/api/cities", "/error").permitAll()
                .requestMatchers("/api/admin/roles").hasRole("ADMIN")
                .requestMatchers("/api/admin/**").hasAnyRole("ADMIN", "ORGANIZER")
                .requestMatchers("/api/gate/**").hasAnyRole("ADMIN", "STAFF")
                .requestMatchers("/api", "/api/**").authenticated()
                .requestMatchers(HttpMethod.GET, "/**").permitAll()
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
