package br.com.acerto.auth;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates the first admin at startup while no admin exists (ADR-0010), from
 * {@code ACERTO_ADMIN_EMAIL} and {@code ACERTO_ADMIN_PASSWORD}. Credentials never come from the
 * repository, and once an admin exists the variables are ignored, so they can be removed.
 */
@Component
@EnableConfigurationProperties(AdminBootstrap.Properties.class)
@RequiredArgsConstructor
@Slf4j
class AdminBootstrap implements ApplicationRunner {

    private final Properties properties;
    private final UserAccountRepository users;
    private final PasswordEncoder passwordEncoder;

    @ConfigurationProperties("acerto.admin")
    record Properties(String email, String password) {

        boolean isComplete() {
            return email != null && !email.isBlank() && password != null && !password.isEmpty();
        }

        @Override
        public String toString() {
            return "Properties[email=" + email + ", password=***]";
        }
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (users.existsByRole(Role.ADMIN)) {
            return;
        }
        if (!properties.isComplete()) {
            log.warn("No admin exists. Set ACERTO_ADMIN_EMAIL and ACERTO_ADMIN_PASSWORD to create the first one.");
            return;
        }
        Credentials.checkPassword(properties.password(), properties.email());
        UserAccount admin = users.save(UserAccount.admin(properties.email(), passwordEncoder.encode(properties.password())));
        log.info("Created the first admin, {}", admin.getEmail());
    }
}
