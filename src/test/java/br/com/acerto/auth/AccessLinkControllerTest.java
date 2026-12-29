package br.com.acerto.auth;

import br.com.acerto.auth.AccessLinkService.LinkDetails;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Optional;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@WebMvcTest(AccessLinkController.class)
@Import(SecurityConfig.class)
@WithAnonymousUser
class AccessLinkControllerTest {

    private static final String TOKEN = "tok3n";
    private static final String PASSWORD = "correct horse battery";
    private static final LinkDetails NEW_LOGIN = new LinkDetails("Jane Doe", Optional.empty());
    private static final LinkDetails RESET = new LinkDetails("Jane Doe", Optional.of("jane@example.com"));

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private AccessLinkService service;

    @Test
    @DisplayName("An anonymous visitor opens a link and sees e-mail and password fields")
    void showsNewLoginForm() throws Exception {
        when(service.inspect(TOKEN)).thenReturn(Optional.of(NEW_LOGIN));

        mvc.perform(get("/access/{token}", TOKEN))
                .andExpect(status().isOk())
                .andExpect(view().name("auth/access"))
                .andExpect(content().string(containsString("Olá, Jane Doe!")))
                .andExpect(content().string(containsString("name=\"email\"")))
                .andExpect(content().string(containsString("name=\"password\"")));
    }

    @Test
    @DisplayName("On a password reset the form shows the current login and asks no e-mail")
    void showsResetForm() throws Exception {
        when(service.inspect(TOKEN)).thenReturn(Optional.of(RESET));

        mvc.perform(get("/access/{token}", TOKEN))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("jane@example.com")))
                .andExpect(content().string(not(containsString("name=\"email\""))));
    }

    @Test
    @DisplayName("An unusable link gets the same not-found page, whatever the reason")
    void invalidLink() throws Exception {
        when(service.inspect(TOKEN)).thenReturn(Optional.empty());

        mvc.perform(get("/access/{token}", TOKEN))
                .andExpect(status().isNotFound())
                .andExpect(view().name("auth/access-invalid"));
        mvc.perform(post("/access/{token}", TOKEN).with(csrf())
                        .param("email", "jane@example.com")
                        .param("password", PASSWORD).param("passwordConfirmation", PASSWORD))
                .andExpect(status().isNotFound());
        verify(service, never()).redeem(anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("Saving redeems the link and sends to the login page")
    void redeems() throws Exception {
        when(service.inspect(TOKEN)).thenReturn(Optional.of(NEW_LOGIN));

        mvc.perform(post("/access/{token}", TOKEN).with(csrf())
                        .param("email", "jane@example.com")
                        .param("password", PASSWORD).param("passwordConfirmation", PASSWORD))
                .andExpect(redirectedUrl("/login?access"));
        verify(service).redeem(TOKEN, "jane@example.com", PASSWORD);
    }

    @Test
    @DisplayName("Refuses an invalid e-mail, a short password and a confirmation that differs")
    void validates() throws Exception {
        when(service.inspect(TOKEN)).thenReturn(Optional.of(NEW_LOGIN));

        mvc.perform(post("/access/{token}", TOKEN).with(csrf())
                        .param("email", "jane")
                        .param("password", "short").param("passwordConfirmation", "other"))
                .andExpect(status().isOk())
                .andExpect(view().name("auth/access"))
                .andExpect(model().attributeHasFieldErrors("form", "email", "password", "passwordConfirmation"))
                .andExpect(content().string(not(containsString("value=\"short\""))));
        verify(service, never()).redeem(anyString(), any(), anyString());
    }

    @Test
    @DisplayName("Tells the limit when the e-mail is too long")
    void refusesLongEmail() throws Exception {
        when(service.inspect(TOKEN)).thenReturn(Optional.of(NEW_LOGIN));

        mvc.perform(post("/access/{token}", TOKEN).with(csrf())
                        .param("email", "a".repeat(117) + "@example.com")
                        .param("password", PASSWORD).param("passwordConfirmation", PASSWORD))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrorCode("form", "email", "invalid"))
                .andExpect(content().string(containsString("com até 128 caracteres")));
        verify(service, never()).redeem(anyString(), any(), anyString());
    }

    @Test
    @DisplayName("On a reset the password is checked against the current login")
    void resetRefusesPasswordFromLogin() throws Exception {
        when(service.inspect(TOKEN)).thenReturn(Optional.of(RESET));

        mvc.perform(post("/access/{token}", TOKEN).with(csrf())
                        .param("password", "jane123456").param("passwordConfirmation", "jane123456"))
                .andExpect(model().attributeHasFieldErrorCode("form", "password", "weak"));
        verify(service, never()).redeem(anyString(), any(), anyString());
    }

    @Test
    @DisplayName("On a reset the e-mail is not required")
    void resetNeedsNoEmail() throws Exception {
        when(service.inspect(TOKEN)).thenReturn(Optional.of(RESET));

        mvc.perform(post("/access/{token}", TOKEN).with(csrf())
                        .param("password", PASSWORD).param("passwordConfirmation", PASSWORD))
                .andExpect(redirectedUrl("/login?access"));
        verify(service).redeem(TOKEN, null, PASSWORD);
    }

    @Test
    @DisplayName("Shows an e-mail already in use as a field error")
    void duplicateEmail() throws Exception {
        when(service.inspect(TOKEN)).thenReturn(Optional.of(NEW_LOGIN));
        doThrow(new DuplicateEmailException("jane@example.com")).when(service).redeem(TOKEN, "jane@example.com", PASSWORD);

        mvc.perform(post("/access/{token}", TOKEN).with(csrf())
                        .param("email", "jane@example.com")
                        .param("password", PASSWORD).param("passwordConfirmation", PASSWORD))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrorCode("form", "email", "duplicate"));
    }

    @Test
    @DisplayName("Needs the CSRF token like every form")
    void requiresCsrf() throws Exception {
        mvc.perform(post("/access/{token}", TOKEN)
                        .param("email", "jane@example.com")
                        .param("password", PASSWORD).param("passwordConfirmation", PASSWORD))
                .andExpect(status().isForbidden());
    }
}
