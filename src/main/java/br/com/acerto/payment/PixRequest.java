package br.com.acerto.payment;

import java.math.BigDecimal;
import java.time.Duration;

/**
 * What the provider is asked to create. Built only from what is saved with the payment, so asking
 * again after a lost answer sends the same request (ADR-0020).
 *
 * @param externalReference Acerto's own id for the payment, also the idempotency key
 * @param validity          how long the Pix can be paid, counted by the provider from its creation
 */
public record PixRequest(String externalReference, BigDecimal amount, String payerEmail, Duration validity) {

    /** Leaves the e-mail out, so it cannot end up in a log. */
    @Override
    public String toString() {
        return "PixRequest[" + externalReference + ", " + amount + ", " + validity + "]";
    }
}
