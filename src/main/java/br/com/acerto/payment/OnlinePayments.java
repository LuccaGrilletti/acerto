package br.com.acerto.payment;

import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * What a customer does with online payments (ADR-0019): start one and follow it. Nothing here confirms
 * a payment. Every method takes the client id, which the customer area takes from the session; method
 * security checks it is the logged-in customer's, and another client's payment is treated as not found.
 */
@Service
@PreAuthorize("hasRole('CLIENT') and principal.actsFor(#clientId)")
@RequiredArgsConstructor
public class OnlinePayments {

    private final OnlinePaymentRepository payments;
    private final OnlinePaymentRecorder recorder;
    private final OnlinePaymentChecker checker;
    private final PaymentSettings settings;
    private final Clock clock;

    /** The most the customer may pay online now; zero when they owe nothing or online payments are off. */
    public BigDecimal payable(UUID clientId) {
        return settings.enabled() ? recorder.payable(clientId) : BigDecimal.ZERO;
    }

    /** Whether to offer the customer to pay: online payments are on and they owe something. */
    public boolean canPay(UUID clientId) {
        return payable(clientId).signum() > 0;
    }

    /**
     * Saves a Pix payment and creates it at the provider. Saved first, so an answer that gets lost
     * leaves a record to ask about. Not transactional, because the provider may take seconds.
     *
     * @param payerEmail the customer's login e-mail, which the provider requires (ADR-0020)
     */
    public OnlinePayment startPix(UUID clientId, String payerEmail, BigDecimal amount) {
        if (!settings.enabled()) {
            throw new OnlinePaymentRuleException(OnlinePaymentRule.UNAVAILABLE);
        }
        return checker.register(recorder.open(clientId, payerEmail, amount));
    }

    public OnlinePayment get(UUID clientId, UUID paymentId) {
        return payments.findByIdAndClientId(paymentId, clientId)
                .orElseThrow(() -> new OnlinePaymentNotFoundException(paymentId));
    }

    /** Payments the customer started and can still pay, latest first. */
    public List<OnlinePayment> open(UUID clientId) {
        return settings.enabled() ? payments.findOpen(clientId, LocalDateTime.now(clock)) : List.of();
    }
}
