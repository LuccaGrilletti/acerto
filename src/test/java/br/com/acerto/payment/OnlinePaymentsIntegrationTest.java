package br.com.acerto.payment;

import br.com.acerto.MutableClock;
import br.com.acerto.TestcontainersConfiguration;
import br.com.acerto.account.AccountEntry;
import br.com.acerto.account.ClientAccount;
import br.com.acerto.account.ConfirmedPayments;
import br.com.acerto.account.EntryType;
import br.com.acerto.account.PaymentMethod;
import br.com.acerto.auth.AuthenticatedUser;
import br.com.acerto.auth.Role;
import br.com.acerto.client.ClientService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.IllegalTransactionStateException;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Online payments against a real PostgreSQL and a provider scripted by each test (ADR-0019): what
 * the provider answers, late, twice or not at all, and what ends up in the ledger.
 */
@SpringBootTest(properties = {
        // The timers stay out of the way: tests run the job themselves.
        "acerto.payments.check-interval=1h", "acerto.payments.late-check-interval=1h"})
@Import({TestcontainersConfiguration.class, OnlinePaymentsIntegrationTest.Clocks.class})
class OnlinePaymentsIntegrationTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 28, 10, 0);
    private static final BigDecimal DEBT = new BigDecimal("50.00");
    private static final BigDecimal TWENTY = new BigDecimal("20.00");

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean
        @Primary
        MutableClock mutableClock() {
            return new MutableClock(NOW, ZoneId.of("America/Sao_Paulo"));
        }
    }

    @MockitoBean
    private PaymentGateway gateway;

    @Autowired
    private OnlinePayments payments;
    @Autowired
    private OnlinePaymentChecker checker;
    @Autowired
    private OnlinePaymentJob job;
    @Autowired
    private OnlinePaymentRepository repository;
    @Autowired
    private ConfirmedPayments confirmedPayments;
    @Autowired
    private ClientAccount account;
    @Autowired
    private ClientService clientService;
    @Autowired
    private MutableClock clock;
    @Autowired
    private JdbcTemplate jdbc;

    private UUID jane;
    private UUID john;

    @BeforeEach
    void setUp() {
        clock.set(NOW);
        jdbc.execute("TRUNCATE clients CASCADE");
        logInAsAdmin();
        jane = clientService.register("Jane Doe", "11999990000").getId();
        john = clientService.register("John Doe", "11888880000").getId();
        account.charge(jane, DEBT, "Pedido");
        logInAs(jane);
        when(gateway.createPix(anyString(), any(), any())).thenReturn(unpaid());
        when(gateway.find(anyString())).thenReturn(Optional.of(unpaid()));
    }

    @AfterEach
    void logOut() {
        SecurityContextHolder.clearContext();
    }

    private static void logInAsAdmin() {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                "admin", null, List.of(new SimpleGrantedAuthority(Role.ADMIN.authority()))));
    }

    private static void logInAs(UUID clientId) {
        var user = new AuthenticatedUser(UUID.randomUUID(), clientId, "client@example.com", Role.CLIENT, true, null);
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(user, null, user.getAuthorities()));
    }

    private static ProviderPayment unpaid() {
        return new ProviderPayment("code", Optional.empty());
    }

    private void providerReceived(OnlinePayment payment, String amount, LocalDateTime paidAt) {
        when(gateway.find(payment.getProviderId())).thenReturn(Optional.of(new ProviderPayment("code",
                Optional.of(new Receipt(new BigDecimal(amount), "E" + payment.getProviderId(), paidAt)))));
    }

    /** Runs the job as its timer does, with nobody logged in. */
    private void runJob() {
        SecurityContextHolder.clearContext();
        job.checkOpen();
        logInAs(jane);
    }

    private OnlinePayment reload(OnlinePayment payment) {
        return repository.findById(payment.getId()).orElseThrow();
    }

    private void assertStatus(OnlinePaymentStatus expected, OnlinePayment payment) {
        assertEquals(expected, reload(payment).getStatus());
    }

    private void assertBalance(String expected) {
        assertEquals(new BigDecimal(expected), account.balance(jane));
    }

    private List<AccountEntry> ledgerPayments() {
        return account.statement(jane).entries().stream().filter(e -> e.getType() == EntryType.PAYMENT).toList();
    }

    private static void assertRule(OnlinePaymentRule expected, Executable action) {
        assertEquals(expected, assertThrows(OnlinePaymentRuleException.class, action).getRule());
    }

    @Test
    @DisplayName("Starting a payment creates it at the provider and changes no balance")
    void startsPayment() {
        OnlinePayment payment = payments.startPix(jane, TWENTY);

        assertEquals(OnlinePaymentStatus.PENDING, payment.getStatus());
        assertEquals("code", payment.getPixCode());
        verify(gateway).createPix(payment.getProviderId(), TWENTY, Duration.ofMinutes(30));
        assertBalance("50.00");
        assertEquals(List.of(payment.getId()), payments.open(jane).stream().map(OnlinePayment::getId).toList());
    }

    @Test
    @DisplayName("Once the provider confirms, the job credits the client, linked to the ledger entry")
    void jobConfirms() {
        OnlinePayment payment = payments.startPix(jane, TWENTY);
        runJob();
        assertStatus(OnlinePaymentStatus.PENDING, payment);

        providerReceived(payment, "20.00", NOW.plusMinutes(1));
        runJob();
        runJob();

        assertBalance("30.00");
        AccountEntry entry = ledgerPayments().getFirst();
        assertEquals(1, ledgerPayments().size());
        assertEquals(PaymentMethod.PIX, entry.getPaymentMethod());
        assertEquals(NOW.toLocalDate(), entry.getEffectiveDate());
        assertEquals(entry.getId(), reload(payment).getAccountEntryId());
        assertTrue(payments.open(jane).isEmpty());
    }

    @Test
    @DisplayName("Many confirmations at the same time credit the client once")
    void concurrentConfirmationsCreditOnce() throws Exception {
        OnlinePayment payment = payments.startPix(jane, TWENTY);
        int checks = 8;
        CyclicBarrier allAnswered = new CyclicBarrier(checks);
        var paid = Optional.of(new ProviderPayment("code", Optional.of(new Receipt(TWENTY, "E1", NOW))));
        // Every check gets the "paid" answer before any of them records it.
        when(gateway.find(payment.getProviderId())).thenAnswer(call -> {
            allAnswered.await(20, TimeUnit.SECONDS);
            return paid;
        });

        try (ExecutorService threads = Executors.newFixedThreadPool(checks)) {
            List<Future<?>> running = new ArrayList<>();
            for (int i = 0; i < checks; i++) {
                running.add(threads.submit(() -> checker.check(payment.getId())));
            }
            for (Future<?> check : running) {
                check.get(30, TimeUnit.SECONDS);
            }
        }

        assertEquals(1, ledgerPayments().size());
        assertBalance("30.00");
        assertStatus(OnlinePaymentStatus.PAID, payment);
    }

    @Test
    @DisplayName("A lost answer keeps the payment, and the job finds it at the provider")
    void recoversFromLostAnswer() {
        when(gateway.createPix(anyString(), any(), any()))
                .thenThrow(new PaymentUnavailableException("timeout", null));
        OnlinePayment payment = payments.startPix(jane, TWENTY);
        assertEquals(OnlinePaymentStatus.CREATED, payment.getStatus());

        runJob();
        verify(gateway, never()).find(anyString());

        clock.set(NOW.plusMinutes(2));
        runJob();
        assertStatus(OnlinePaymentStatus.PENDING, payment);
    }

    @Test
    @DisplayName("A payment that never reached the provider is created there, with the time it has left")
    void createsMissingPayment() {
        when(gateway.createPix(anyString(), any(), any()))
                .thenThrow(new PaymentUnavailableException("timeout", null)).thenReturn(unpaid());
        when(gateway.find(anyString())).thenReturn(Optional.empty());
        OnlinePayment payment = payments.startPix(jane, TWENTY);

        clock.set(NOW.plusMinutes(2));
        runJob();

        verify(gateway).createPix(payment.getProviderId(), TWENTY, Duration.ofMinutes(28));
        assertStatus(OnlinePaymentStatus.PENDING, payment);
    }

    @Test
    @DisplayName("A refusal by the provider closes the payment")
    void refusedByProvider() {
        when(gateway.createPix(anyString(), any(), any())).thenThrow(new PaymentRefusedException("no"));

        assertEquals(OnlinePaymentStatus.FAILED, payments.startPix(jane, TWENTY).getStatus());
        assertTrue(payments.open(jane).isEmpty());
    }

    @Test
    @DisplayName("At the end of its time, a payment is asked about once more before it expires")
    void lastQueryBeforeExpiring() {
        OnlinePayment unpaid = payments.startPix(jane, TWENTY);
        OnlinePayment paidAtTheEnd = payments.startPix(jane, new BigDecimal("5.00"));
        providerReceived(paidAtTheEnd, "5.00", NOW.plusMinutes(29));

        clock.set(NOW.plusMinutes(30));
        runJob();

        assertStatus(OnlinePaymentStatus.EXPIRED, unpaid);
        assertStatus(OnlinePaymentStatus.PAID, paidAtTheEnd);
        assertBalance("45.00");
    }

    @Test
    @DisplayName("Money the provider confirms after the payment expired is credited")
    void confirmedAfterExpiring() {
        OnlinePayment payment = payments.startPix(jane, TWENTY);
        clock.set(NOW.plusMinutes(30));
        runJob();
        assertStatus(OnlinePaymentStatus.EXPIRED, payment);

        providerReceived(payment, "20.00", NOW.plusMinutes(29));
        job.checkExpired();

        assertStatus(OnlinePaymentStatus.PAID, payment);
        assertBalance("30.00");
    }

    @Test
    @DisplayName("The ledger gets what arrived: less leaves debt, more becomes credit")
    void creditsWhatArrived() {
        OnlinePayment less = payments.startPix(jane, TWENTY);
        providerReceived(less, "15.00", NOW);
        runJob();
        assertBalance("35.00");

        OnlinePayment more = payments.startPix(jane, TWENTY);
        providerReceived(more, "40.00", NOW);
        runJob();
        assertBalance("-5.00");
        assertEquals(new BigDecimal("40.00"), reload(more).getReceivedAmount());
    }

    @Test
    @DisplayName("A payment dated tomorrow by the provider's clock is recorded today")
    void providerClockAhead() {
        clock.set(LocalDate.of(2026, 12, 28).atTime(23, 59, 59));
        OnlinePayment payment = payments.startPix(jane, TWENTY);
        providerReceived(payment, "20.00", LocalDate.of(2026, 12, 29).atStartOfDay());

        runJob();

        assertEquals(LocalDate.of(2026, 12, 28), ledgerPayments().getFirst().getEffectiveDate());
    }

    @Test
    @DisplayName("One payment failing to be checked does not stop the others")
    void failureIsIsolated() {
        OnlinePayment broken = payments.startPix(jane, TWENTY);
        OnlinePayment fine = payments.startPix(jane, TWENTY);
        when(gateway.find(broken.getProviderId())).thenThrow(new PaymentUnavailableException("down", null));
        providerReceived(fine, "20.00", NOW);

        runJob();

        assertStatus(OnlinePaymentStatus.PENDING, broken);
        assertStatus(OnlinePaymentStatus.PAID, fine);
    }

    @Test
    @DisplayName("Pays the balance in full or in part, never more than what is owed")
    void limitedToDebt() {
        assertEquals(DEBT, payments.payable(jane));
        assertRule(OnlinePaymentRule.AMOUNT_ABOVE_DEBT, () -> payments.startPix(jane, new BigDecimal("50.01")));
        assertEquals(OnlinePaymentStatus.PENDING, payments.startPix(jane, DEBT).getStatus());

        logInAs(john);
        assertEquals(0, payments.payable(john).signum());
        assertRule(OnlinePaymentRule.NOTHING_TO_PAY, () -> payments.startPix(john, BigDecimal.ONE));
    }

    @Test
    @DisplayName("Limits how many payments wait at once; an expired one leaves room")
    void limitsOpenPayments() {
        for (int i = 0; i < 3; i++) {
            payments.startPix(jane, BigDecimal.ONE);
        }
        assertRule(OnlinePaymentRule.TOO_MANY_OPEN, () -> payments.startPix(jane, BigDecimal.ONE));

        clock.set(NOW.plusMinutes(30));
        assertEquals(OnlinePaymentStatus.PENDING, payments.startPix(jane, BigDecimal.ONE).getStatus());
    }

    @Test
    @DisplayName("A customer only reaches their own payments")
    void ownPaymentsOnly() {
        OnlinePayment payment = payments.startPix(jane, TWENTY);
        assertEquals(payment.getId(), payments.get(jane, payment.getId()).getId());
        assertTrue(payments.canPay(jane));

        logInAs(john);
        assertFalse(payments.canPay(john));
        assertThrows(OnlinePaymentNotFoundException.class, () -> payments.get(john, payment.getId()));
        assertThrows(AccessDeniedException.class, () -> payments.get(jane, payment.getId()));
        assertThrows(AccessDeniedException.class, () -> payments.startPix(jane, TWENTY));
        assertThrows(AccessDeniedException.class, () -> payments.open(jane));
        assertThrows(AccessDeniedException.class, () -> payments.payable(jane));
    }

    @Test
    @DisplayName("The ledger takes a confirmed payment only inside the transaction that marks it paid")
    void ledgerNeedsTransaction() {
        assertThrows(IllegalTransactionStateException.class, () -> confirmedPayments.record(
                jane, TWENTY, PaymentMethod.PIX, NOW.toLocalDate(), "Pago pelo app"));
    }
}
