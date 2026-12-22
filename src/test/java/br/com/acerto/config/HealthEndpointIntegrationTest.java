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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The health endpoint, for the container's health check: public, but with the status only. Every
 * other actuator endpoint stays behind the login like any unknown URL.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class HealthEndpointIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Test
    @DisplayName("Health, liveness and readiness answer anonymous callers with no detail about the parts")
    void healthIsPublicAndBare() throws Exception {
        for (String url : new String[]{"/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness"}) {
            mvc.perform(get(url))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("UP"))
                    .andExpect(jsonPath("$.components").doesNotExist())
                    .andExpect(jsonPath("$.details").doesNotExist());
        }
    }

    @Test
    @DisplayName("Other actuator endpoints are not open to anonymous callers")
    void otherEndpointsNeedLogin() throws Exception {
        for (String url : new String[]{"/actuator", "/actuator/env", "/actuator/info", "/actuator/health/db"}) {
            mvc.perform(get(url).accept(MediaType.TEXT_HTML)).andExpect(redirectedUrl("/login"));
        }
    }
}
