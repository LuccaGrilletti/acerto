package br.com.acerto.auth;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationEventPublisher;
import org.springframework.security.authentication.DefaultAuthenticationEventPublisher;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.event.AuthenticationFailureLockedEvent;
import org.springframework.security.authentication.event.AuthenticationFailureServiceExceptionEvent;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.core.session.SessionRegistryImpl;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.authentication.ExceptionMappingAuthenticationFailureHandler;
import org.springframework.security.web.session.HttpSessionEventPublisher;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;

import java.time.Clock;
import java.util.Map;

/**
 * Session-based form login (ADR-0003) with the roles and rules of ADR-0010. URL groups are the
 * first layer; method security on the services is the second. Anything not listed here needs a
 * login, so a new screen is protected by default.
 */
@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity
@EnableConfigurationProperties(LoginThrottle.Properties.class)
public class SecurityConfig {

    /**
     * Pages, with no inline scripts or styles: stylesheets and scripts come from this origin only.
     * Images may also be data: URIs, which the stylesheet uses for its icons and which cannot run code.
     */
    private static final String CONTENT_SECURITY_POLICY =
            "default-src 'self'; img-src 'self' data:; frame-ancestors 'none'; form-action 'self'; base-uri 'self'; "
                    + "object-src 'none'";

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, SessionRegistry sessionRegistry,
                                            UserDetailsService users, PasswordEncoder passwordEncoder,
                                            LoginThrottle loginThrottle, ApplicationEventPublisher events)
            throws Exception {
        http
                .authenticationManager(throttledLogin(users, passwordEncoder, loginThrottle, events))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/login", "/error", "/access/**").permitAll()
                        // Static files hold no data and style the login page too.
                        .requestMatchers("/css/**", "/js/**", "/fonts/**", "/img/**").permitAll()
                        // The container's health check. The answer is the status alone (application.yaml).
                        .requestMatchers("/actuator/health", "/actuator/health/liveness",
                                "/actuator/health/readiness").permitAll()
                        .requestMatchers("/admin/**").hasRole(Role.ADMIN.name())
                        .requestMatchers("/client/**").hasRole(Role.CLIENT.name())
                        .anyRequest().authenticated())
                .formLogin(form -> form
                        .loginPage("/login")
                        .usernameParameter("email")
                        .successHandler(new LandingPageHandler())
                        .failureHandler(loginFailureHandler())
                        .permitAll())
                .logout(logout -> logout
                        .logoutSuccessUrl("/login?logout"))
                // No limit on sessions per user; the registry exists so sessions can be ended.
                .sessionManagement(session -> session
                        .maximumSessions(-1)
                        .sessionRegistry(sessionRegistry)
                        .expiredUrl("/login?expired"))
                .headers(headers -> headers
                        .contentSecurityPolicy(csp -> csp.policyDirectives(CONTENT_SECURITY_POLICY))
                        // Access links carry a secret in the path: never leak it in a Referer header.
                        .referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.NO_REFERRER)));
        return http.build();
    }

    /**
     * The only way to log in. Set on the chain as a manager without a parent: added as one more
     * provider, a refusal would fall through to the default provider, which has no limits.
     */
    private static AuthenticationManager throttledLogin(UserDetailsService users, PasswordEncoder passwordEncoder,
                                                        LoginThrottle loginThrottle, ApplicationEventPublisher events) {
        DaoAuthenticationProvider passwords = new DaoAuthenticationProvider(users);
        passwords.setPasswordEncoder(passwordEncoder);
        ProviderManager manager = new ProviderManager(new ThrottledAuthenticationProvider(passwords, loginThrottle));
        manager.setAuthenticationEventPublisher(loginEvents(events));
        return manager;
    }

    /**
     * Publishes every login and failure, for {@link SecurityAuditLog}. A manager built here publishes
     * nothing by default, and the default publisher skips failures it has no mapping for: a refusal by
     * the limits counts as a locked account, and any other unknown failure as a service failure.
     */
    private static AuthenticationEventPublisher loginEvents(ApplicationEventPublisher events) {
        var publisher = new DefaultAuthenticationEventPublisher(events);
        publisher.setAdditionalExceptionMappings(
                Map.of(TooManyLoginAttemptsException.class, AuthenticationFailureLockedEvent.class));
        publisher.setDefaultAuthenticationFailureEvent(AuthenticationFailureServiceExceptionEvent.class);
        return publisher;
    }

    /** One message for every failure (ADR-0010), except for too many attempts, which says to wait. */
    private static AuthenticationFailureHandler loginFailureHandler() {
        var handler = new ExceptionMappingAuthenticationFailureHandler();
        handler.setDefaultFailureUrl("/login?error");
        handler.setExceptionMappings(Map.of(TooManyLoginAttemptsException.class.getName(), "/login?throttled"));
        return handler;
    }

    /** Measures elapsed time only, so it does not depend on the business clock and its time zone. */
    @Bean
    LoginThrottle loginThrottle(LoginThrottle.Properties properties) {
        return new LoginThrottle(properties, Clock.systemUTC());
    }

    @Bean
    SessionRegistry sessionRegistry() {
        return new SessionRegistryImpl();
    }

    /** Tells the registry when sessions end (logout, timeout), so it does not grow forever. */
    @Bean
    static HttpSessionEventPublisher httpSessionEventPublisher() {
        return new HttpSessionEventPublisher();
    }

    /** BCrypt today; the stored hashes carry their algorithm, so it can change without a migration. */
    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }
}
