package br.com.acerto.account;

import br.com.acerto.client.Client;
import br.com.acerto.client.ClientNotFoundException;
import br.com.acerto.client.ClientService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import br.com.acerto.auth.SecurityConfig;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasProperty;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@WebMvcTest(AccountController.class)
@Import(SecurityConfig.class)
@WithMockUser(roles = "ADMIN")
class AccountControllerTest {

    private static final UUID JANE_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID JOHN_ID = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID ANA_ID = UUID.fromString("00000000-0000-0000-0000-000000000003");
    private static final UUID ENTRY_ID = UUID.fromString("00000000-0000-0000-0000-000000000100");
    private static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 18, 14, 30);
    private static final LocalDate TODAY = NOW.toLocalDate();

    @TestConfiguration
    static class FixedClock {
        @Bean
        Clock clock() {
            return Clock.fixed(ZonedDateTime.of(NOW, ZONE).toInstant(), ZONE);
        }
    }

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private ClientAccount account;

    @MockitoBean
    private ClientService clientService;

    private static Client client(UUID id, String name, String phone) {
        Client client = Client.create(name, phone);
        ReflectionTestUtils.setField(client, "id", id);
        return client;
    }

    private static AccountEntry saved(AccountEntry entry, UUID id) {
        ReflectionTestUtils.setField(entry, "id", id);
        return entry;
    }

    @Test
    @DisplayName("Lists each client's situation and the total to receive, counting only debts")
    void listsAccounts() throws Exception {
        when(clientService.list()).thenReturn(List.of(
                client(ANA_ID, "Ana", "11777770000"),
                client(JANE_ID, "Jane Doe", "11999990000"),
                client(JOHN_ID, "John Doe", "11888880000")));
        when(account.balances()).thenReturn(Map.of(
                JANE_ID, new BigDecimal("1234.50"),
                JOHN_ID, new BigDecimal("-20.00")));

        mvc.perform(get("/admin/accounts"))
                .andExpect(status().isOk())
                .andExpect(view().name("accounts/list"))
                .andExpect(content().string(containsString("A receber: <strong>R$ 1.234,50</strong>")))
                .andExpect(content().string(containsString("Deve R$ 1.234,50")))
                .andExpect(content().string(containsString("Crédito de R$ 20,00")))
                .andExpect(content().string(containsString("Em dia")))
                .andExpect(content().string(containsString("/admin/accounts/" + JANE_ID)));
    }

    @Test
    @DisplayName("Shows the statement with signed amounts, payment method and reversal state")
    void showsStatement() throws Exception {
        AccountEntry charge = saved(AccountEntry.charge(JANE_ID, new BigDecimal("30"), "Pedido 1", NOW), ENTRY_ID);
        AccountEntry payment = saved(AccountEntry.payment(JANE_ID, new BigDecimal("50"), PaymentMethod.PIX,
                TODAY.minusDays(2), null, NOW), UUID.randomUUID());
        AccountEntry reversal = saved(AccountEntry.reversalOf(payment, "PIX não caiu", NOW), UUID.randomUUID());
        when(clientService.get(JANE_ID)).thenReturn(client(JANE_ID, "Jane Doe", "11999990000"));
        when(account.statement(JANE_ID)).thenReturn(
                new AccountStatement(new BigDecimal("30.00"), List.of(reversal, charge, payment)));

        mvc.perform(get("/admin/accounts/{id}", JANE_ID))
                .andExpect(status().isOk())
                .andExpect(view().name("accounts/statement"))
                .andExpect(content().string(containsString("Conta de Jane Doe")))
                .andExpect(content().string(containsString("Deve R$ 30,00")))
                .andExpect(content().string(containsString("+ R$ 30,00")))
                .andExpect(content().string(containsString("- R$ 50,00")))
                .andExpect(content().string(containsString("(PIX)")))
                .andExpect(content().string(containsString("(estornado)")))
                .andExpect(content().string(containsString("16/12/2026")))
                .andExpect(content().string(containsString(
                        "/admin/accounts/" + JANE_ID + "/entries/" + ENTRY_ID + "/reverse")))
                .andExpect(content().string(not(containsString(
                        "/entries/" + payment.getId() + "/reverse"))))
                .andExpect(content().string(not(containsString(
                        "/entries/" + reversal.getId() + "/reverse"))))
                .andExpect(model().attribute("paymentForm",
                        hasProperty("paidOn", is(TODAY))));
    }

    @Test
    @DisplayName("Shows a credit and an empty statement")
    void showsCreditAndEmptyStatement() throws Exception {
        when(clientService.get(JANE_ID)).thenReturn(client(JANE_ID, "Jane Doe", "11999990000"));
        when(account.statement(JANE_ID)).thenReturn(new AccountStatement(new BigDecimal("-15.00"), List.of()));

        mvc.perform(get("/admin/accounts/{id}", JANE_ID))
                .andExpect(content().string(containsString("Crédito de R$ 15,00")))
                .andExpect(content().string(containsString("Nenhum lançamento.")));
    }

    @Test
    @DisplayName("Returns 404 for an unknown client")
    void returnsNotFoundForUnknownClient() throws Exception {
        when(clientService.get(JANE_ID)).thenThrow(new ClientNotFoundException(JANE_ID));

        mvc.perform(get("/admin/accounts/{id}", JANE_ID))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Records a payment and returns to the statement")
    void receivesPayment() throws Exception {
        mvc.perform(post("/admin/accounts/{id}/payments", JANE_ID).with(csrf())
                        .param("amount", "50.00")
                        .param("method", "PIX")
                        .param("paidOn", "2026-12-16")
                        .param("description", "Semana passada"))
                .andExpect(redirectedUrl("/admin/accounts/" + JANE_ID))
                .andExpect(flash().attribute("message", "Pagamento registrado"));

        verify(account).receivePayment(JANE_ID, new BigDecimal("50.00"), PaymentMethod.PIX,
                LocalDate.of(2026, 12, 16), "Semana passada");
    }

    @Test
    @DisplayName("Rejects a payment without amount, method or date")
    void rejectsIncompletePayment() throws Exception {
        when(clientService.get(JANE_ID)).thenReturn(client(JANE_ID, "Jane Doe", "11999990000"));
        when(account.statement(JANE_ID)).thenReturn(new AccountStatement(new BigDecimal("0.00"), List.of()));

        mvc.perform(post("/admin/accounts/{id}/payments", JANE_ID).with(csrf())
                        .param("amount", "")
                        .param("method", "")
                        .param("paidOn", ""))
                .andExpect(status().isOk())
                .andExpect(view().name("accounts/statement"))
                .andExpect(model().attributeHasFieldErrors("paymentForm", "amount", "method", "paidOn"))
                .andExpect(model().attributeExists("adjustmentForm"));

        verify(account, never()).receivePayment(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("Shows a future payment date as a message on the payment form")
    void rejectsFuturePayment() throws Exception {
        when(clientService.get(JANE_ID)).thenReturn(client(JANE_ID, "Jane Doe", "11999990000"));
        when(account.statement(JANE_ID)).thenReturn(new AccountStatement(new BigDecimal("0.00"), List.of()));
        when(account.receivePayment(any(), any(), any(), any(), any()))
                .thenThrow(new AccountRuleException(AccountRule.PAYMENT_DATE_IN_FUTURE));

        mvc.perform(post("/admin/accounts/{id}/payments", JANE_ID).with(csrf())
                        .param("amount", "50.00")
                        .param("method", "CASH")
                        .param("paidOn", "2026-12-25"))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasErrors("paymentForm"))
                .andExpect(content().string(containsString("A data do pagamento não pode estar no futuro")));
    }

    @Test
    @DisplayName("Turns the chosen direction into the adjustment's sign")
    void adjustsInBothDirections() throws Exception {
        mvc.perform(post("/admin/accounts/{id}/adjustments", JANE_ID).with(csrf())
                        .param("direction", "DECREASE_DEBT")
                        .param("amount", "5.00")
                        .param("reason", "Desconto"))
                .andExpect(redirectedUrl("/admin/accounts/" + JANE_ID))
                .andExpect(flash().attribute("message", "Ajuste registrado"));
        mvc.perform(post("/admin/accounts/{id}/adjustments", JANE_ID).with(csrf())
                        .param("direction", "INCREASE_DEBT")
                        .param("amount", "2.50")
                        .param("reason", "Embalagem"))
                .andExpect(redirectedUrl("/admin/accounts/" + JANE_ID));

        verify(account).adjust(JANE_ID, new BigDecimal("-5.00"), "Desconto");
        verify(account).adjust(JANE_ID, new BigDecimal("2.50"), "Embalagem");
    }

    @Test
    @DisplayName("Requires direction, amount and reason for an adjustment")
    void rejectsIncompleteAdjustment() throws Exception {
        when(clientService.get(JANE_ID)).thenReturn(client(JANE_ID, "Jane Doe", "11999990000"));
        when(account.statement(JANE_ID)).thenReturn(new AccountStatement(new BigDecimal("0.00"), List.of()));

        mvc.perform(post("/admin/accounts/{id}/adjustments", JANE_ID).with(csrf())
                        .param("amount", "0")
                        .param("reason", " "))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("adjustmentForm", "direction", "amount", "reason"))
                .andExpect(model().attributeExists("paymentForm"));

        verify(account, never()).adjust(any(), any(), any());
    }

    @Test
    @DisplayName("Reverses an entry of the client and returns to the statement")
    void reversesEntry() throws Exception {
        mvc.perform(post("/admin/accounts/{id}/entries/{entryId}/reverse", JANE_ID, ENTRY_ID).with(csrf())
                        .param("reason", "Lançado errado"))
                .andExpect(redirectedUrl("/admin/accounts/" + JANE_ID))
                .andExpect(flash().attribute("message", "Lançamento estornado"));

        verify(account).reverse(JANE_ID, ENTRY_ID, "Lançado errado");
    }

    @Test
    @DisplayName("Explains a refused reversal")
    void explainsRefusedReversal() throws Exception {
        when(account.reverse(any(), any(), any())).thenThrow(new AccountRuleException(AccountRule.ALREADY_REVERSED));

        mvc.perform(post("/admin/accounts/{id}/entries/{entryId}/reverse", JANE_ID, ENTRY_ID).with(csrf())
                        .param("reason", "De novo"))
                .andExpect(redirectedUrl("/admin/accounts/" + JANE_ID))
                .andExpect(flash().attribute("error", "Este lançamento já foi estornado"));
    }

    @Test
    @DisplayName("Returns 404 when reversing an entry that is not the client's")
    void returnsNotFoundForForeignEntry() throws Exception {
        when(account.reverse(any(), any(), any())).thenThrow(new AccountEntryNotFoundException(ENTRY_ID));

        mvc.perform(post("/admin/accounts/{id}/entries/{entryId}/reverse", JOHN_ID, ENTRY_ID).with(csrf())
                        .param("reason", "Erro"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Rejects a POST without a CSRF token")
    void rejectsPostWithoutCsrf() throws Exception {
        mvc.perform(post("/admin/accounts/{id}/payments", JANE_ID)
                        .param("amount", "50.00").param("method", "PIX").param("paidOn", "2026-12-16"))
                .andExpect(status().isForbidden());

        verify(account, never()).receivePayment(any(), any(), any(), any(), any());
    }

    @Test
    @WithAnonymousUser
    @DisplayName("Sends an anonymous visitor to the login page")
    void redirectsAnonymousToLogin() throws Exception {
        mvc.perform(get("/admin/accounts").accept(MediaType.TEXT_HTML))
                .andExpect(redirectedUrl("/login"));

        verify(account, never()).balances();
    }

    @Test
    @DisplayName("Shows discounts received and a discount form on the statement")
    void showsDiscounts() throws Exception {
        AccountEntry charge = saved(AccountEntry.charge(JANE_ID, new BigDecimal("330"), "Pedidos", NOW), ENTRY_ID);
        AccountEntry discount = saved(AccountEntry.discount(JANE_ID, new BigDecimal("50"), "Ajudou na entrega", NOW),
                UUID.randomUUID());
        when(clientService.get(JANE_ID)).thenReturn(client(JANE_ID, "Jane Doe", "11999990000"));
        when(account.statement(JANE_ID)).thenReturn(
                new AccountStatement(new BigDecimal("280.00"), List.of(discount, charge)));

        mvc.perform(get("/admin/accounts/{id}", JANE_ID))
                .andExpect(content().string(containsString("Deve R$ 280,00")))
                .andExpect(content().string(containsString("Descontos e cortesias recebidos: R$ 50,00")))
                .andExpect(content().string(containsString("Desconto")))
                .andExpect(content().string(containsString("Ajudou na entrega")))
                .andExpect(content().string(containsString("/admin/accounts/" + JANE_ID + "/discounts")));
    }

    @Test
    @DisplayName("Grants a discount on the balance and returns to the statement")
    void grantsDiscount() throws Exception {
        mvc.perform(post("/admin/accounts/{id}/discounts", JANE_ID).with(csrf())
                        .param("amount", "50.00")
                        .param("reason", "Ajudou na organização"))
                .andExpect(redirectedUrl("/admin/accounts/" + JANE_ID))
                .andExpect(flash().attribute("message", "Desconto registrado"));

        verify(account).grantDiscount(JANE_ID, new BigDecimal("50.00"), "Ajudou na organização");
    }

    @Test
    @DisplayName("Explains a discount larger than the debt on the discount form")
    void rejectsDiscountAboveDebt() throws Exception {
        when(clientService.get(JANE_ID)).thenReturn(client(JANE_ID, "Jane Doe", "11999990000"));
        when(account.statement(JANE_ID)).thenReturn(new AccountStatement(new BigDecimal("30.00"), List.of()));
        when(account.grantDiscount(any(), any(), any()))
                .thenThrow(new AccountRuleException(AccountRule.DISCOUNT_EXCEEDS_DEBT));

        mvc.perform(post("/admin/accounts/{id}/discounts", JANE_ID).with(csrf())
                        .param("amount", "50.00")
                        .param("reason", "Demais"))
                .andExpect(status().isOk())
                .andExpect(view().name("accounts/statement"))
                .andExpect(model().attributeHasErrors("discountForm"))
                .andExpect(model().attributeExists("paymentForm", "adjustmentForm"))
                .andExpect(content().string(containsString("O desconto não pode ser maior do que o cliente deve")));
    }

    @Test
    @DisplayName("Requires amount and reason for a discount")
    void rejectsIncompleteDiscount() throws Exception {
        when(clientService.get(JANE_ID)).thenReturn(client(JANE_ID, "Jane Doe", "11999990000"));
        when(account.statement(JANE_ID)).thenReturn(new AccountStatement(new BigDecimal("30.00"), List.of()));

        mvc.perform(post("/admin/accounts/{id}/discounts", JANE_ID).with(csrf())
                        .param("amount", "")
                        .param("reason", " "))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("discountForm", "amount", "reason"));

        verify(account, never()).grantDiscount(any(), any(), any());
    }
}
