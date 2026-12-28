package br.com.acerto.config;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;

import java.util.List;

/**
 * Stops the prod profile at startup when a setting it needs is missing, naming every one that is,
 * or when payments are set to the fake provider, which would write off debts nobody paid (ADR-0019).
 * application-prod.yaml reads them without defaults, but Spring binds an unresolved placeholder as
 * text, so the failure would otherwise be a confusing one from the connection pool.
 */
@Configuration(proxyBeanMethods = false)
@Profile("prod")
class RequiredProductionSettings {

    static final List<String> REQUIRED = List.of("ACERTO_DB_URL", "ACERTO_DB_USERNAME", "ACERTO_DB_PASSWORD");

    /** A bean factory post-processor runs before any other bean is created, the datasource included. */
    @Bean
    static BeanFactoryPostProcessor requireProductionSettings(Environment environment) {
        return beanFactory -> {
            List<String> missing = REQUIRED.stream()
                    .filter(name -> environment.getProperty(name, "").isBlank())
                    .toList();
            if (!missing.isEmpty()) {
                throw new IllegalStateException("Missing production settings: " + String.join(", ", missing));
            }
            if ("fake".equalsIgnoreCase(environment.getProperty("acerto.payments.provider", "").strip())) {
                throw new IllegalStateException("The fake payment provider cannot run in production");
            }
        };
    }
}
