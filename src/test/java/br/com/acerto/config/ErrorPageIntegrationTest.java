package br.com.acerto.config;

import br.com.acerto.TestcontainersConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The error page that replaces Spring's default one: a message in Portuguese for the status, and
 * nothing of the failure itself. MockMvc does not forward to /error, so the test calls it as the
 * servlet container does, with the error's request attributes.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ErrorPageIntegrationTest {

    @Autowired
    private MockMvc mvc;

    private ResultActions error(int status, String message) throws Exception {
        return mvc.perform(get("/error").accept(MediaType.TEXT_HTML)
                .requestAttr("jakarta.servlet.error.status_code", status)
                .requestAttr("jakarta.servlet.error.request_uri", "/admin/secret")
                .requestAttr("jakarta.servlet.error.message", message)
                .requestAttr("jakarta.servlet.error.exception", new IllegalStateException(message)));
    }

    @Test
    @DisplayName("Each status gets its own message, and the page never shows what failed")
    void showsMessageForStatus() throws Exception {
        error(404, "internal detail").andExpect(status().isNotFound())
                .andExpect(content().string(allOf(containsString("Página não encontrada"), hidesTheFailure())));
        error(403, "internal detail").andExpect(status().isForbidden())
                .andExpect(content().string(allOf(containsString("Acesso negado"), hidesTheFailure())));
        error(500, "internal detail").andExpect(status().isInternalServerError())
                .andExpect(content().string(allOf(containsString("Algo deu errado"), hidesTheFailure())));
    }

    private static org.hamcrest.Matcher<String> hidesTheFailure() {
        return allOf(not(containsString("internal detail")), not(containsString("IllegalStateException")),
                not(containsString("/admin/secret")), not(containsString("Whitelabel")));
    }
}
