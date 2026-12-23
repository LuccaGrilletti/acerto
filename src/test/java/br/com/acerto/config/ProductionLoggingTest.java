package br.com.acerto.config;

import br.com.acerto.AcertoApplication;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * In prod every line the app writes is one JSON object (Elastic Common Schema), so a log collector
 * reads fields instead of parsing text, and a multi-line stack trace stays one record. The banner
 * would be the one plain-text line, so prod does not print it.
 */
@ExtendWith(OutputCaptureExtension.class)
class ProductionLoggingTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    @DisplayName("In prod, every line of output is a JSON log record, the startup failure included")
    void prodLogsJsonOnly(CapturedOutput output) {
        // Missing database settings stop the app early, but only after logging has started.
        assertThatThrownBy(() -> new SpringApplicationBuilder(AcertoApplication.class)
                .profiles("prod")
                .web(WebApplicationType.NONE)
                .run().close())
                .isInstanceOf(IllegalStateException.class);

        List<JsonNode> records = output.getOut().lines()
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
}
