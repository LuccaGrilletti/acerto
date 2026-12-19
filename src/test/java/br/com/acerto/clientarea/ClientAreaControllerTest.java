package br.com.acerto.clientarea;

import br.com.acerto.auth.AuthenticatedUser;
import br.com.acerto.auth.Role;
import br.com.acerto.auth.SecurityConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@WebMvcTest(ClientAreaController.class)
@Import(SecurityConfig.class)
class ClientAreaControllerTest {

    private static final AuthenticatedUser JANE = new AuthenticatedUser(UUID.randomUUID(), UUID.randomUUID(),
            "jane@example.com", Role.CLIENT, true, null);

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private ClientAreaService service;

    @Test
    @DisplayName("Greets the customer and shows what they owe, with a logout button")
    void showsDebt() throws Exception {
        when(service.home(JANE)).thenReturn(new ClientHome("Jane Doe", new BigDecimal("1234.50")));

        mvc.perform(get("/client").with(user(JANE)))
                .andExpect(status().isOk())
                .andExpect(view().name("clientarea/home"))
                .andExpect(content().string(containsString("Olá, Jane Doe!")))
                .andExpect(content().string(containsString("Você deve R$ 1.234,50")))
                .andExpect(content().string(containsString("jane@example.com")))
                .andExpect(content().string(containsString("action=\"/logout\"")));
    }

    @Test
    @DisplayName("Shows a credit and a settled account")
    void showsCreditAndSettled() throws Exception {
        when(service.home(JANE)).thenReturn(new ClientHome("Jane Doe", new BigDecimal("-20.00")));
        mvc.perform(get("/client").with(user(JANE)))
                .andExpect(content().string(containsString("Você tem crédito de R$ 20,00")));

        when(service.home(JANE)).thenReturn(new ClientHome("Jane Doe", BigDecimal.ZERO));
        mvc.perform(get("/client").with(user(JANE)))
                .andExpect(content().string(containsString("Sua conta está em dia.")));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("An admin is not a customer")
    void adminForbidden() throws Exception {
        mvc.perform(get("/client")).andExpect(status().isForbidden());
        verify(service, never()).home(any());
    }

    @Test
    @WithAnonymousUser
    @DisplayName("Sends an anonymous visitor to the login page")
    void anonymousGoesToLogin() throws Exception {
        mvc.perform(get("/client").accept(MediaType.TEXT_HTML)).andExpect(redirectedUrl("/login"));
    }
}
