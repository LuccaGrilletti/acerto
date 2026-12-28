package br.com.acerto.payment;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Optional;

/**
 * The payment provider (ADR-0019). Both methods may take seconds, so they are never called inside a
 * database transaction.
 */
public interface PaymentGateway {

    /**
     * Creates a Pix payment under the id chosen by Acerto.
     *
     * @throws PaymentRefusedException     the provider answered no: the payment does not exist there
     * @throws PaymentUnavailableException no clear answer: the payment may exist, so query it by id
     */
    ProviderPayment createPix(String providerId, BigDecimal amount, Duration validity);

    /**
     * The payment's current state, the only proof that it was paid. Empty if the provider does not know it.
     *
     * @throws PaymentUnavailableException no clear answer
     */
    Optional<ProviderPayment> find(String providerId);
}
