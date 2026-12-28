package br.com.acerto.config;

import br.com.acerto.AcertoApplication;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The prod profile must not start on the development database settings of application.yaml: a
 * missing variable stops the app at startup, before any connection, with its name in the error.
 */
class ProductionConfigurationTest {

    private static SpringApplicationBuilder prod() {
        return new SpringApplicationBuilder(AcertoApplication.class)
                .profiles("prod")
                .web(WebApplicationType.NONE);
    }

    @Test
    @DisplayName("In prod, the app refuses to start without the database settings and names them")
    void prodNeedsDatabaseSettings() {
        assertThatThrownBy(() -> prod().run().close())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Missing production settings: ACERTO_DB_URL, ACERTO_DB_USERNAME, ACERTO_DB_PASSWORD");
    }

    @Test
    @DisplayName("A blank setting counts as missing")
    void blankCountsAsMissing() {
        assertThatThrownBy(() -> prod().properties(
                        "ACERTO_DB_URL=jdbc:postgresql://db/acerto", "ACERTO_DB_USERNAME=acerto", "ACERTO_DB_PASSWORD= ")
                .run().close())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Missing production settings: ACERTO_DB_PASSWORD");
    }

    @Test
    @DisplayName("The fake payment provider is refused in prod, however it is set")
    void fakePaymentsRefused() {
        assertThatThrownBy(() -> prod().run("--ACERTO_DB_URL=jdbc:postgresql://db/acerto",
                        "--ACERTO_DB_USERNAME=acerto", "--ACERTO_DB_PASSWORD=secret",
                        "--acerto.payments.provider=FAKE")
                .close())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("The fake payment provider cannot run in production");
    }
}
