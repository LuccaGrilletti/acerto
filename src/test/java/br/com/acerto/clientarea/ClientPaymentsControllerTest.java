package br.com.acerto.clientarea;

import br.com.acerto.auth.AuthenticatedUser;
import br.com.acerto.auth.Role;
import br.com.acerto.auth.SecurityConfig;
import br.com.acerto.payment.OnlinePayment;
import br.com.acerto.payment.OnlinePaymentNotFoundException;
import br.com.acerto.payment.OnlinePaymentRule;
import br.com.acerto.payment.OnlinePaymentRuleException;
import br.com.acerto.payment.OnlinePaymentStatus;
import br.com.acerto.payment.OnlinePayments;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ClientPaymentsController.class)
@Import(SecurityConfig.class)
class ClientPaymentsControllerTest {

    private static final UUID CLIENT = UUID.randomUUID();
    private static final AuthenticatedUser JANE = new AuthenticatedUser(UUID.randomUUID(), CLIENT,
            "jane@example.com", Role.CLIENT, true, null);
    private static final UUID PAYMENT = UUID.randomUUID();
    private static final BigDecimal DEBT = new BigDecimal("1050.00");

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private OnlinePayments payments;

    @BeforeEach
    void owes() {
        when(payments.payable(CLIENT)).thenReturn(DEBT);
    }

    private static OnlinePayment payment(OnlinePaymentStatus status) {
        OnlinePayment payment = OnlinePayment.pix(CLIENT, JANE.getUsername(), new BigDecimal("20"),
                LocalDateTime.of(2026, 12, 28, 10, 0), Duration.ofMinutes(30));
        ReflectionTestUtils.setField(payment, "id", PAYMENT);
        ReflectionTestUtils.setField(payment, "status", status);
        ReflectionTestUtils.setField(payment, "pixCode", "the-pix-code");
        ReflectionTestUtils.setField(payment, "receivedAmount", new BigDecimal("20.00"));
        return payment;
    }

    @Test
    @DisplayName("The form starts with the whole debt and lists payments still waiting")
    void showsForm() throws Exception {
        when(payments.open(CLIENT)).thenReturn(List.of(payment(OnlinePaymentStatus.PENDING)));

        mvc.perform(get("/client/payments").with(user(JANE)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("R$ 1.050,00")))
                .andExpect(content().string(containsString("value=\"1050.00\"")))
                .andExpect(content().string(containsString("href=\"/client/payments/" + PAYMENT + "\"")))
                .andExpect(content().string(containsString("Vale até 10:30")));
    }

    @Test
    @DisplayName("Without a debt there is no form")
    void nothingToPay() throws Exception {
        when(payments.payable(CLIENT)).thenReturn(BigDecimal.ZERO);

        mvc.perform(get("/client/payments").with(user(JANE)))
                .andExpect(content().string(containsString("Não há nada a pagar")))
                .andExpect(content().string(not(containsString("Gerar código Pix"))));
    }

    @Test
    @DisplayName("Starts the payment for the session's client, whatever the request says, and shows it")
    void starts() throws Exception {
        when(payments.startPix(CLIENT, "jane@example.com", new BigDecimal("20.00"))).thenReturn(payment(OnlinePaymentStatus.PENDING));

        mvc.perform(post("/client/payments").with(user(JANE)).with(csrf())
                        .param("amount", "20.00").param("clientId", UUID.randomUUID().toString()))
                .andExpect(redirectedUrl("/client/payments/" + PAYMENT));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "0", "-5", "1.001", "abc"})
    @DisplayName("Refuses an amount that is missing or not valid")
    void refusesInvalidAmount(String amount) throws Exception {
        mvc.perform(post("/client/payments").with(user(JANE)).with(csrf()).param("amount", amount))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("role=\"alert\"")));
        verify(payments, never()).startPix(any(), any(), any());
    }

    @Test
    @DisplayName("Explains a broken rule on the form")
    void explainsRule() throws Exception {
        when(payments.startPix(any(), any(), any()))
                .thenThrow(new OnlinePaymentRuleException(OnlinePaymentRule.AMOUNT_ABOVE_DEBT));

        mvc.perform(post("/client/payments").with(user(JANE)).with(csrf()).param("amount", "2000"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(OnlinePaymentRule.AMOUNT_ABOVE_DEBT.getMessage())));
    }

    @ParameterizedTest
    @CsvSource({"CREATED,Estamos gerando,true", "PENDING,the-pix-code,true", "PAID,'Recebemos R$ 20,00',false",
            "EXPIRED,O prazo deste código terminou,false", "FAILED,Nada foi cobrado,false"})
    @DisplayName("Each status has its text, and only an open payment is watched by the script")
    void showsEachStatus(OnlinePaymentStatus status, String text, boolean watched) throws Exception {
        when(payments.get(CLIENT, PAYMENT)).thenReturn(payment(status));
        String watch = "data-reloads-when-changed=\"/client/payments/" + PAYMENT + "/status\"";

        mvc.perform(get("/client/payments/" + PAYMENT).with(user(JANE)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(text)))
                .andExpect(content().string(watched ? containsString(watch) : not(containsString("data-reloads"))));
        mvc.perform(get("/client/payments/" + PAYMENT + "/status").with(user(JANE)))
                .andExpect(content().string(status.name()));
    }

    @Test
    @DisplayName("Another client's payment is not found, page or status")
    void othersNotFound() throws Exception {
        when(payments.get(CLIENT, PAYMENT)).thenThrow(new OnlinePaymentNotFoundException(PAYMENT));

        mvc.perform(get("/client/payments/" + PAYMENT).with(user(JANE))).andExpect(status().isNotFound());
        mvc.perform(get("/client/payments/" + PAYMENT + "/status").with(user(JANE))).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Starting needs the CSRF token")
    void needsCsrf() throws Exception {
        mvc.perform(post("/client/payments").with(user(JANE)).param("amount", "20"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("An admin does not pay here")
    void adminForbidden() throws Exception {
        mvc.perform(get("/client/payments")).andExpect(status().isForbidden());
    }
}
