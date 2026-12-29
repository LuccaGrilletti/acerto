package br.com.acerto.payment;

import java.util.Optional;

/**
 * The payment provider (ADR-0019, ADR-0020). Both methods may take seconds, so they are never called
 * inside a database transaction.
 */
public interface PaymentGateway {

    /**
     * Creates a Pix payment. Repeating the same request returns the payment that already exists.
     *
     * @throws PaymentRefusedException     the provider answered no: there is nothing the customer can pay
     * @throws PaymentUnavailableException no clear answer: the payment may exist, so repeat the request
     */
    ProviderPayment createPix(PixRequest request);

    /**
     * The payment's current state, the only proof that it was paid. Empty if the provider does not know it.
     *
     * @param orderId the provider's own id, from {@link ProviderPayment#orderId()}
     * @throws PaymentUnavailableException no clear answer
     */
    Optional<ProviderPayment> find(String orderId);
}
