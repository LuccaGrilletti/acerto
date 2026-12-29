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
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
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
    private static final String EMAIL = "client@example.com";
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
        when(gateway.createPix(any())).thenAnswer(call -> unpaid(call.<PixRequest>getArgument(0)));
        when(gateway.find(anyString()))
                .thenAnswer(call -> Optional.of(new ProviderPayment(call.getArgument(0), "code", Optional.empty())));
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
        var user = new AuthenticatedUser(UUID.randomUUID(), clientId, EMAIL, Role.CLIENT, true, null);
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(user, null, user.getAuthorities()));
    }

    private static ProviderPayment unpaid(PixRequest request) {
        return new ProviderPayment("ORD" + request.externalReference(), "code", Optional.empty());
    }

    private void providerReceived(OnlinePayment payment, String amount, LocalDateTime paidAt) {
        String orderId = payment.getProviderOrderId();
        when(gateway.find(orderId)).thenReturn(Optional.of(new ProviderPayment(orderId, "code",
                Optional.of(new Receipt(new BigDecimal(amount), "E" + orderId, paidAt)))));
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
        OnlinePayment payment = payments.startPix(jane, EMAIL, TWENTY);

        assertEquals(OnlinePaymentStatus.PENDING, payment.getStatus());
        assertEquals("code", payment.getPixCode());
        assertEquals("ORD" + payment.getExternalReference(), payment.getProviderOrderId());
        verify(gateway).createPix(
                new PixRequest(payment.getExternalReference(), TWENTY, EMAIL, Duration.ofMinutes(30)));
        assertBalance("50.00");
        assertEquals(List.of(payment.getId()), payments.open(jane).stream().map(OnlinePayment::getId).toList());
    }

    @Test
    @DisplayName("Once the provider confirms, the job credits the client, linked to the ledger entry")
    void jobConfirms() {
        OnlinePayment payment = payments.startPix(jane, EMAIL, TWENTY);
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
        OnlinePayment payment = payments.startPix(jane, EMAIL, TWENTY);
        int checks = 8;
        CyclicBarrier allAnswered = new CyclicBarrier(checks);
        var paid = Optional.of(new ProviderPayment(payment.getProviderOrderId(), "code",
                Optional.of(new Receipt(TWENTY, "E1", NOW))));
        // Every check gets the "paid" answer before any of them records it.
        when(gateway.find(payment.getProviderOrderId())).thenAnswer(call -> {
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
    @DisplayName("After a lost answer, the job sends the same request again, whatever time it has left")
    void recoversFromLostAnswer() {
        doThrow(new PaymentUnavailableException("timeout", null))
                .doAnswer(call -> unpaid(call.getArgument(0)))
                .when(gateway).createPix(any());
        OnlinePayment payment = payments.startPix(jane, EMAIL, TWENTY);
        assertEquals(OnlinePaymentStatus.CREATED, payment.getStatus());

        runJob();
        verify(gateway, times(1)).createPix(any());

        clock.set(NOW.plusMinutes(2));
        runJob();

        verify(gateway, times(2)).createPix(
                new PixRequest(payment.getExternalReference(), TWENTY, EMAIL, Duration.ofMinutes(30)));
        verify(gateway, never()).find(anyString());
        assertStatus(OnlinePaymentStatus.PENDING, payment);
    }

    @Test
    @DisplayName("A payment the provider never answered about expires without being created late")
    void unansweredExpires() {
        doThrow(new PaymentUnavailableException("timeout", null)).when(gateway).createPix(any());
        OnlinePayment payment = payments.startPix(jane, EMAIL, TWENTY);

        clock.set(NOW.plusMinutes(30));
        runJob();
        job.checkExpired();

        assertStatus(OnlinePaymentStatus.EXPIRED, payment);
        verify(gateway, times(1)).createPix(any());
        verify(gateway, never()).find(anyString());
    }

    @Test
    @DisplayName("A payment the provider no longer knows still expires")
    void unknownToProviderExpires() {
        OnlinePayment payment = payments.startPix(jane, EMAIL, TWENTY);
        when(gateway.find(anyString())).thenReturn(Optional.empty());
        runJob();
        assertStatus(OnlinePaymentStatus.PENDING, payment);

        clock.set(NOW.plusMinutes(30));
        runJob();

        assertStatus(OnlinePaymentStatus.EXPIRED, payment);
    }

    @Test
    @DisplayName("A refusal by the provider closes the payment")
    void refusedByProvider() {
        doThrow(new PaymentRefusedException("no")).when(gateway).createPix(any());

        assertEquals(OnlinePaymentStatus.FAILED, payments.startPix(jane, EMAIL, TWENTY).getStatus());
        assertTrue(payments.open(jane).isEmpty());
    }

    @Test
    @DisplayName("At the end of its time, a payment is asked about once more before it expires")
    void lastQueryBeforeExpiring() {
        OnlinePayment unpaid = payments.startPix(jane, EMAIL, TWENTY);
        OnlinePayment paidAtTheEnd = payments.startPix(jane, EMAIL, new BigDecimal("5.00"));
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
        OnlinePayment payment = payments.startPix(jane, EMAIL, TWENTY);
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
        OnlinePayment less = payments.startPix(jane, EMAIL, TWENTY);
        providerReceived(less, "15.00", NOW);
        runJob();
        assertBalance("35.00");

        OnlinePayment more = payments.startPix(jane, EMAIL, TWENTY);
        providerReceived(more, "40.00", NOW);
        runJob();
        assertBalance("-5.00");
        assertEquals(new BigDecimal("40.00"), reload(more).getReceivedAmount());
    }

    @Test
    @DisplayName("A payment dated tomorrow by the provider's clock is recorded today")
    void providerClockAhead() {
        clock.set(LocalDate.of(2026, 12, 28).atTime(23, 59, 59));
        OnlinePayment payment = payments.startPix(jane, EMAIL, TWENTY);
        providerReceived(payment, "20.00", LocalDate.of(2026, 12, 29).atStartOfDay());

        runJob();

        assertEquals(LocalDate.of(2026, 12, 28), ledgerPayments().getFirst().getEffectiveDate());
    }

    @Test
    @DisplayName("One payment failing to be checked does not stop the others")
    void failureIsIsolated() {
        OnlinePayment broken = payments.startPix(jane, EMAIL, TWENTY);
        OnlinePayment fine = payments.startPix(jane, EMAIL, TWENTY);
        when(gateway.find(broken.getProviderOrderId())).thenThrow(new PaymentUnavailableException("down", null));
        providerReceived(fine, "20.00", NOW);

        runJob();

        assertStatus(OnlinePaymentStatus.PENDING, broken);
        assertStatus(OnlinePaymentStatus.PAID, fine);
    }

    @Test
    @DisplayName("Pays the balance in full or in part, never more than what is owed")
    void limitedToDebt() {
        assertEquals(DEBT, payments.payable(jane));
        assertRule(OnlinePaymentRule.AMOUNT_ABOVE_DEBT, () -> payments.startPix(jane, EMAIL, new BigDecimal("50.01")));
        assertEquals(OnlinePaymentStatus.PENDING, payments.startPix(jane, EMAIL, DEBT).getStatus());

        logInAs(john);
        assertEquals(0, payments.payable(john).signum());
        assertRule(OnlinePaymentRule.NOTHING_TO_PAY, () -> payments.startPix(john, EMAIL, BigDecimal.ONE));
    }

    @Test
    @DisplayName("Limits how many payments wait at once; an expired one leaves room")
    void limitsOpenPayments() {
        for (int i = 0; i < 3; i++) {
            payments.startPix(jane, EMAIL, BigDecimal.ONE);
        }
        assertRule(OnlinePaymentRule.TOO_MANY_OPEN, () -> payments.startPix(jane, EMAIL, BigDecimal.ONE));

        clock.set(NOW.plusMinutes(30));
        assertEquals(OnlinePaymentStatus.PENDING, payments.startPix(jane, EMAIL, BigDecimal.ONE).getStatus());
    }

    @Test
    @DisplayName("A customer only reaches their own payments")
    void ownPaymentsOnly() {
        OnlinePayment payment = payments.startPix(jane, EMAIL, TWENTY);
        assertEquals(payment.getId(), payments.get(jane, payment.getId()).getId());
        assertTrue(payments.canPay(jane));

        logInAs(john);
        assertFalse(payments.canPay(john));
        assertThrows(OnlinePaymentNotFoundException.class, () -> payments.get(john, payment.getId()));
        assertThrows(AccessDeniedException.class, () -> payments.get(jane, payment.getId()));
        assertThrows(AccessDeniedException.class, () -> payments.startPix(jane, EMAIL, TWENTY));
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
