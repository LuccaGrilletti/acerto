package br.com.acerto.auth;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The URL rules of SecurityConfig, against probe endpoints in each area, so the rules are tested
 * apart from any real screen.
 */
@WebMvcTest(LoginController.class)
@Import({SecurityConfig.class, SecurityConfigTest.Probe.class})
class SecurityConfigTest {

    @Autowired
    private MockMvc mvc;

    @RestController
    static class Probe {

        @GetMapping({"/admin/probe", "/client/probe", "/other/probe"})
        String get() {
            return "ok";
        }

        @PostMapping("/admin/probe")
        String post() {
            return "ok";
        }
    }

    private static AuthenticatedUser admin() {
        return new AuthenticatedUser(UUID.randomUUID(), null, "admin@example.com", Role.ADMIN, true, null);
    }

    private static AuthenticatedUser client() {
        return new AuthenticatedUser(UUID.randomUUID(), UUID.randomUUID(), "jane@example.com", Role.CLIENT, true, null);
    }

    @Test
    @WithAnonymousUser
    @DisplayName("Anonymous visitors are sent to the login page, in every area")
    void anonymousGoesToLogin() throws Exception {
        for (String url : new String[]{"/admin/probe", "/client/probe", "/other/probe", "/"}) {
            mvc.perform(get(url).accept(MediaType.TEXT_HTML)).andExpect(redirectedUrl("/login"));
        }
    }

    @Test
    @WithAnonymousUser
    @DisplayName("The login page is public and shows one message for any failure")
    void loginPageIsPublic() throws Exception {
        mvc.perform(get("/login").param("error", ""))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("E-mail ou senha inválidos")))
                .andExpect(content().string(containsString("name=\"_csrf\"")));
    }

    @Test
    @WithAnonymousUser
    @DisplayName("The login page asks to wait after too many attempts")
    void loginPageShowsThrottling() throws Exception {
        mvc.perform(get("/login").param("throttled", ""))
                .andExpect(content().string(containsString("Muitas tentativas")))
                .andExpect(content().string(not(containsString("E-mail ou senha inválidos"))));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("An admin reaches the admin area but not the customer area")
    void adminArea() throws Exception {
        mvc.perform(get("/admin/probe")).andExpect(status().isOk());
        mvc.perform(get("/client/probe")).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "CLIENT")
    @DisplayName("A customer reaches the customer area but not the admin area")
    void clientArea() throws Exception {
        mvc.perform(get("/client/probe")).andExpect(status().isOk());
        mvc.perform(get("/admin/probe")).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser
    @DisplayName("A user with no known role reaches neither area")
    void unknownRole() throws Exception {
        mvc.perform(get("/admin/probe")).andExpect(status().isForbidden());
        mvc.perform(get("/client/probe")).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("A form submission without the CSRF token is refused")
    void requiresCsrf() throws Exception {
        mvc.perform(post("/admin/probe")).andExpect(status().isForbidden());
        mvc.perform(post("/admin/probe").with(csrf())).andExpect(status().isOk());
    }

    @Test
    @DisplayName("The landing page sends each role to its own area")
    void landingRedirectsByRole() throws Exception {
        mvc.perform(get("/").with(user(admin()))).andExpect(redirectedUrl("/admin/orders"));
        mvc.perform(get("/").with(user(client()))).andExpect(redirectedUrl("/client"));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("Sends a strict content security policy and no referrer")
    void securityHeaders() throws Exception {
        mvc.perform(get("/admin/probe"))
                .andExpect(header().string("Content-Security-Policy", containsString("default-src 'self'")))
                .andExpect(header().string("Content-Security-Policy", containsString("frame-ancestors 'none'")))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("The policy allows no inline styles or scripts, and data: only for images")
    void noInlineCode() throws Exception {
        mvc.perform(get("/admin/probe"))
                .andExpect(header().string("Content-Security-Policy", containsString("img-src 'self' data:;")))
                .andExpect(header().string("Content-Security-Policy", not(containsString("unsafe-inline"))))
                .andExpect(header().string("Content-Security-Policy", not(containsString("unsafe-eval"))));
    }

    @Test
    @WithAnonymousUser
    @DisplayName("Styles, scripts, fonts and images are public, so the login page is styled before anyone logs in")
    void staticFilesArePublic() throws Exception {
        mvc.perform(get("/css/acerto.css"))
                .andExpect(status().isOk());
        mvc.perform(get("/css/vendor/pico.classless.min.css"))
                .andExpect(status().isOk());
        mvc.perform(get("/js/acerto.js"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("text/javascript"));
        for (String font : List.of("figtree", "gabarito")) {
            mvc.perform(get("/fonts/{font}.woff2", font))
                    .andExpect(status().isOk())
                    .andExpect(content().contentType("font/woff2"));
        }
        for (String image : List.of("plate", "icon")) {
            mvc.perform(get("/img/{image}.svg", image))
                    .andExpect(status().isOk())
                    .andExpect(content().contentType("image/svg+xml"));
        }
    }

    @Test
    @WithAnonymousUser
    @DisplayName("The login page uses the shared layout, sized for phones")
    void loginPageUsesLayout() throws Exception {
        mvc.perform(get("/login"))
                .andExpect(content().string(containsString("name=\"viewport\"")))
                .andExpect(content().string(containsString("href=\"/css/acerto.css\"")))
                .andExpect(content().string(containsString("<main>")));
    }
}
