package br.com.acerto.payment;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

/**
 * Asks the provider about a payment and records the answer (ADR-0019). The only path to a confirmed
 * payment, whoever asks for the check. Not transactional: no database lock waits for the provider.
 */
@Service
@RequiredArgsConstructor
@Slf4j
class OnlinePaymentChecker {

    private final OnlinePaymentRepository payments;
    private final OnlinePaymentRecorder recorder;
    /** Absent when online payments are off. */
    private final ObjectProvider<PaymentGateway> gateway;
    private final Clock clock;

    /**
     * Sends a saved payment to the provider. Without a clear answer it stays as it is, for {@link #check}
     * to send again: the request is the same, so the provider does not create a second one.
     */
    OnlinePayment register(OnlinePayment payment) {
        try {
            ProviderPayment created = gateway.getObject().createPix(payment.toRequest());
            return recorder.accepted(payment.getId(), created.orderId(), created.pixCode());
        } catch (PaymentRefusedException e) {
            log.warn("The provider refused online payment {}: {}", payment.getId(), e.getMessage());
            return recorder.refused(payment.getId());
        } catch (PaymentUnavailableException e) {
            log.warn("No answer from the provider for online payment {}: {}", payment.getId(), e.getMessage());
            return payment;
        }
    }

    /** Brings the payment up to date. Safe to repeat and to run at the same time as another check. */
    void check(UUID paymentId) {
        OnlinePayment payment = payments.findById(paymentId).orElseThrow();
        if (payment.isPaid()) {
            return;
        }
        // Read before asking, so a payment only expires on an answer given after its time was over.
        LocalDateTime askedAt = LocalDateTime.now(clock);
        if (payment.getProviderOrderId() == null) {
            // Nobody has seen its code, so there is no money to look for.
            if (payment.isPastExpiry(askedAt)) {
                recorder.expire(paymentId, askedAt);
            } else if (payment.isOpen()) {
                register(payment);
            }
            return;
        }
        Optional<Receipt> receipt =
                gateway.getObject().find(payment.getProviderOrderId()).flatMap(ProviderPayment::receipt);
        if (receipt.isPresent()) {
            recorder.confirm(paymentId, receipt.get());
        } else if (payment.isPastExpiry(askedAt)) {
            recorder.expire(paymentId, askedAt);
        }
    }
}
