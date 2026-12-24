package br.com.acerto.config;

import br.com.acerto.AcertoApplication;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * In prod every line the app writes is one JSON object (Elastic Common Schema), so a log collector
 * reads fields instead of parsing text, and a multi-line stack trace stays one record. The banner
 * would be the one plain-text line, so prod does not print it.
 *
 * <p>The app runs in a JVM of its own: in the test JVM another test's application context may
 * already own the logging setup, which Spring Boot then does not redo for a new one.
 */
class ProductionLoggingTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    @DisplayName("In prod, every line of output is a JSON log record, the startup failure included")
    void prodLogsJsonOnly() throws IOException, InterruptedException {
        // Missing database settings stop the app early, but only after logging has started.
        List<String> lines = runProdWithoutDatabaseSettings();

        List<JsonNode> records = lines.stream()
                .filter(line -> !line.isBlank())
                .map(JSON::readTree)
                .toList();

        assertThat(records).isNotEmpty().allSatisfy(json -> {
            assertThat(json.isObject()).isTrue();
            assertThat(json.path("@timestamp").isString()).isTrue();
            assertThat(json.path("log").path("level").isString()).isTrue();
            assertThat(json.path("service").path("name").asString()).isEqualTo("acerto");
        });
        assertThat(records).anySatisfy(json -> {
            assertThat(json.path("log").path("level").asString()).isEqualTo("ERROR");
            assertThat(json.path("error").path("stack_trace").asString())
                    .contains("Missing production settings: ACERTO_DB_URL");
        });
    }

    /** Standard output and standard error together, as a container runtime collects them. */
    private static List<String> runProdWithoutDatabaseSettings() throws IOException, InterruptedException {
        Path output = Files.createTempFile("acerto-prod-log", ".txt");
        try {
            ProcessBuilder builder = new ProcessBuilder(
                    Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                    "-cp", System.getProperty("java.class.path"),
                    AcertoApplication.class.getName(),
                    "--spring.profiles.active=prod",
                    "--spring.main.web-application-type=none")
                    .redirectErrorStream(true)
                    .redirectOutput(output.toFile());
            Map<String, String> environment = builder.environment();
            environment.keySet().removeIf(name -> name.startsWith("ACERTO_") || name.startsWith("SPRING_"));

            Process app = builder.start();
            if (!app.waitFor(2, TimeUnit.MINUTES)) {
                app.destroyForcibly();
                throw new AssertionError("The app did not stop within two minutes");
            }
            assertThat(app.exitValue()).as("exit status").isNotZero();
            return Files.readAllLines(output, StandardCharsets.UTF_8);
        } finally {
            Files.deleteIfExists(output);
        }
    }
}
