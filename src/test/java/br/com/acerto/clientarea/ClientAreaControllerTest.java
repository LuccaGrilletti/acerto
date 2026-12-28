package br.com.acerto.clientarea;

import br.com.acerto.auth.AuthenticatedUser;
import br.com.acerto.auth.Role;
import br.com.acerto.auth.SecurityConfig;
import br.com.acerto.payment.OnlinePayments;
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
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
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

    @MockitoBean
    private OnlinePayments payments;

    @Test
    @DisplayName("Offers to pay on the home page and the statement only when there is something to pay online")
    void offersToPay() throws Exception {
        when(service.home(JANE)).thenReturn(new ClientHome("Jane Doe", new BigDecimal("20.00")));
        when(service.statement(JANE)).thenReturn(new ClientStatement(new BigDecimal("20.00"), List.of()));
        for (String path : List.of("/client", "/client/statement")) {
            when(payments.canPay(JANE.requireClientId())).thenReturn(false);
            mvc.perform(get(path).with(user(JANE)))
                    .andExpect(content().string(not(containsString("/client/payments"))));

            when(payments.canPay(JANE.requireClientId())).thenReturn(true);
            mvc.perform(get(path).with(user(JANE)))
                    .andExpect(content().string(containsString("href=\"/client/payments\"")));
        }
    }

    @Test
    @DisplayName("Greets the customer and shows what they owe, with a logout button")
    void showsDebt() throws Exception {
        when(service.home(JANE)).thenReturn(new ClientHome("Jane Doe", new BigDecimal("1234.50")));

        mvc.perform(get("/client").with(user(JANE)))
                .andExpect(status().isOk())
                .andExpect(view().name("clientarea/home"))
                .andExpect(content().string(containsString("Olá, Jane Doe!")))
                .andExpect(content().string(containsString("Você deve <strong>R$ 1.234,50</strong>")))
                .andExpect(content().string(containsString("jane@example.com")))
                .andExpect(content().string(containsString("action=\"/logout\"")));
    }

    @Test
    @DisplayName("Shows a credit and a settled account")
    void showsCreditAndSettled() throws Exception {
        when(service.home(JANE)).thenReturn(new ClientHome("Jane Doe", new BigDecimal("-20.00")));
        mvc.perform(get("/client").with(user(JANE)))
                .andExpect(content().string(containsString("Você tem crédito de <strong>R$ 20,00</strong>")));

        when(service.home(JANE)).thenReturn(new ClientHome("Jane Doe", BigDecimal.ZERO));
        mvc.perform(get("/client").with(user(JANE)))
                .andExpect(content().string(containsString("Sua conta <strong>Em dia</strong>")));
    }

    @Test
    @DisplayName("Links the customer's orders and statement from the home page")
    void linksAreas() throws Exception {
        when(service.home(JANE)).thenReturn(new ClientHome("Jane Doe", BigDecimal.ZERO));

        mvc.perform(get("/client").with(user(JANE)))
                .andExpect(content().string(containsString("href=\"/client/orders\"")))
                .andExpect(content().string(containsString("href=\"/client/statement\"")));
    }

    @Test
    @DisplayName("Shows the statement lines with signed amounts and cancelled marks")
    void showsStatement() throws Exception {
        when(service.statement(JANE)).thenReturn(new ClientStatement(new BigDecimal("-25.00"), List.of(
                new ClientStatement.Line(LocalDate.of(2026, 12, 21), "Pedido cancelado", new BigDecimal("-50.00"), false),
                new ClientStatement.Line(LocalDate.of(2026, 12, 20), "Pedido para 21/12", new BigDecimal("50.00"), true),
                new ClientStatement.Line(LocalDate.of(2026, 12, 20), "Pagamento (PIX)", new BigDecimal("-25.00"), false))));

        mvc.perform(get("/client/statement").with(user(JANE)))
                .andExpect(status().isOk())
                .andExpect(view().name("clientarea/statement"))
                .andExpect(content().string(containsString("Você tem crédito de <strong>R$ 25,00</strong>")))
                .andExpect(content().string(containsString("Pedido para 21/12")))
                .andExpect(content().string(containsString("(cancelado)")))
                .andExpect(content().string(containsString("+ R$ 50,00")))
                .andExpect(content().string(containsString("- R$ 25,00")))
                .andExpect(content().string(containsString("21/12/2026")));
    }

    @Test
    @DisplayName("Pages use the shared layout: phone viewport, stylesheet and the current section marked")
    void usesLayout() throws Exception {
        when(service.statement(JANE)).thenReturn(new ClientStatement(BigDecimal.ZERO, List.of()));

        mvc.perform(get("/client/statement").with(user(JANE)))
                .andExpect(content().string(containsString("name=\"viewport\"")))
                .andExpect(content().string(containsString("href=\"/css/acerto.css\"")))
                .andExpect(content().string(containsString("<title>Extrato</title>")))
                .andExpect(content().string(containsString(
                        "href=\"/client/statement\" aria-current=\"page\"")))
                .andExpect(content().string(not(containsString(
                        "href=\"/client/orders\" aria-current"))));
    }

    @Test
    @DisplayName("The account menu holds the login, the password change and the logout")
    void showsAccountMenu() throws Exception {
        when(service.statement(JANE)).thenReturn(new ClientStatement(BigDecimal.ZERO, List.of()));

        mvc.perform(get("/client/statement").with(user(JANE)))
                .andExpect(content().string(containsString("<details class=\"account\">")))
                .andExpect(content().string(containsString("<strong>" + JANE.getUsername() + "</strong>")))
                .andExpect(content().string(containsString("href=\"/password\"")))
                .andExpect(content().string(containsString("action=\"/logout\"")))
                .andExpect(content().string(containsString("src=\"/js/acerto.js\"")));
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
