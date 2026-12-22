package br.com.acerto.auth;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(PasswordController.class)
@Import(SecurityConfig.class)
class PasswordControllerTest {

    private static final String CURRENT = "correct horse battery";
    private static final String NEW = "a brand new password";
    private static final AuthenticatedUser ADMIN =
            new AuthenticatedUser(UUID.randomUUID(), null, "admin@example.com", Role.ADMIN, true, null);
    private static final AuthenticatedUser JANE =
            new AuthenticatedUser(UUID.randomUUID(), UUID.randomUUID(), "jane@example.com", Role.CLIENT, true, null);

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private PasswordChangeService service;

    private ResultActions submit(String confirmation) throws Exception {
        return mvc.perform(post("/password").with(user(JANE)).with(csrf())
                .param("currentPassword", CURRENT)
                .param("newPassword", NEW)
                .param("newPasswordConfirmation", confirmation));
    }

    @Test
    @DisplayName("Admins and customers reach the page; visitors go to the login")
    void needsLogin() throws Exception {
        mvc.perform(get("/password").with(user(ADMIN))).andExpect(status().isOk());
        mvc.perform(get("/password").with(user(JANE)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Nova senha")));
        mvc.perform(get("/password")).andExpect(redirectedUrl("/login"));
    }

    @Test
    @DisplayName("Changes the password of whoever is logged in")
    void changes() throws Exception {
        submit(NEW).andExpect(redirectedUrl("/password?changed"));

        verify(service).change(eq(JANE), eq(CURRENT), eq(NEW), any());
    }

    @Test
    @DisplayName("Refuses a confirmation that differs, and never echoes a password")
    void refusesMismatch() throws Exception {
        submit("something else")
                .andExpect(model().attributeHasFieldErrorCode("form", "newPasswordConfirmation", "mismatch"))
                .andExpect(content().string(not(containsString(CURRENT))))
                .andExpect(content().string(not(containsString(NEW))));

        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("Shows each refusal beside its field")
    void showsRefusals() throws Exception {
        doThrow(new WrongPasswordException()).when(service).change(any(), any(), any(), any());
        submit(NEW).andExpect(model().attributeHasFieldErrorCode("form", "currentPassword", "wrong"));

        doThrow(new TooManyLoginAttemptsException()).when(service).change(any(), any(), any(), any());
        submit(NEW).andExpect(content().string(containsString("Muitas tentativas")));

        doThrow(new WeakPasswordException("fraca")).when(service).change(any(), any(), any(), any());
        submit(NEW).andExpect(model().attributeHasFieldErrorCode("form", "newPassword", "weak"));
    }

    @Test
    @WithAnonymousUser
    @DisplayName("Needs a login and the CSRF token")
    void requiresLoginAndCsrf() throws Exception {
        mvc.perform(post("/password").with(csrf())).andExpect(redirectedUrl("/login"));
        mvc.perform(post("/password").with(user(JANE))).andExpect(status().isForbidden());

        verifyNoInteractions(service);
    }
}
