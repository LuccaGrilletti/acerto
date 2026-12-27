package br.com.acerto;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Starts a throwaway PostgreSQL for tests that need the real database, from the very image production
 * runs: it is read from deploy/compose.yaml, so an update there is tested before it is deployed.
 * Spring Boot wires the datasource to it automatically.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    private static final Path PRODUCTION_COMPOSE = Path.of("deploy", "compose.yaml");
    private static final Pattern POSTGRES_IMAGE =
            Pattern.compile("image: postgres:[\\w.-]+@(sha256:[0-9a-f]{64})");

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgresContainer() {
        return new PostgreSQLContainer(productionImage());
    }

    /** By digest alone: Testcontainers does not accept a tag and a digest together. */
    private static String productionImage() {
        try {
            Matcher image = POSTGRES_IMAGE.matcher(Files.readString(PRODUCTION_COMPOSE));
            if (!image.find()) {
                throw new IllegalStateException("No postgres image pinned by digest in " + PRODUCTION_COMPOSE);
            }
            return "postgres@" + image.group(1);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
