package br.com.acerto.payment;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Online payments as configured in {@code acerto.payments.*} (ADR-0019).
 *
 * @param provider         who processes the payments; with {@code NONE}, customers cannot pay online
 * @param pixValidity      how long a Pix can be paid after it is created
 * @param maxOpenPerClient payments one customer may leave waiting at the same time
 */
@ConfigurationProperties("acerto.payments")
public record PaymentSettings(
        @DefaultValue("none") Provider provider,
        @DefaultValue("30m") Duration pixValidity,
        @DefaultValue("3") int maxOpenPerClient) {

    public enum Provider {
        NONE,
        /** Pretends to be a provider, for development and tests. Refused in production. */
        FAKE,
        /** Real payments, or test ones with a test access token (ADR-0020). */
        MERCADO_PAGO
    }

    public PaymentSettings {
        if (pixValidity.isNegative() || pixValidity.isZero()) {
            throw new IllegalArgumentException("pixValidity must be positive");
        }
        if (maxOpenPerClient < 1) {
            throw new IllegalArgumentException("maxOpenPerClient must be at least 1");
        }
    }

    public boolean enabled() {
        return provider != Provider.NONE;
    }
}
