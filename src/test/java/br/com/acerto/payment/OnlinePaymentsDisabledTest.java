package br.com.acerto.payment;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

/** Without a provider (production, for now), nothing is offered, started or asked. */
class OnlinePaymentsDisabledTest {

    private final OnlinePaymentRepository repository = mock();
    private final OnlinePaymentRecorder recorder = mock();
    private final OnlinePaymentChecker checker = mock();
    private final PaymentSettings settings =
            new PaymentSettings(PaymentSettings.Provider.NONE, Duration.ofMinutes(30), 3);

    @Test
    @DisplayName("With online payments off, customers cannot start one")
    void customersCannotPay() {
        var payments = new OnlinePayments(repository, recorder, checker, settings, Clock.systemUTC());
        UUID client = UUID.randomUUID();

        assertEquals(BigDecimal.ZERO, payments.payable(client));
        assertTrue(payments.open(client).isEmpty());
        var refused = assertThrows(OnlinePaymentRuleException.class,
                () -> payments.startPix(client, "jane@example.com", BigDecimal.TEN));
        assertEquals(OnlinePaymentRule.UNAVAILABLE, refused.getRule());
        verifyNoInteractions(repository, recorder, checker);
    }

    @Test
    @DisplayName("With online payments off, the job does nothing")
    void jobRests() {
        var job = new OnlinePaymentJob(repository, checker, settings, Clock.systemUTC());

        job.checkOpen();
        job.checkExpired();

        verifyNoInteractions(repository, checker);
    }
}
