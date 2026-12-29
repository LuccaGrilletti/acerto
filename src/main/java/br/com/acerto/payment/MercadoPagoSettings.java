package br.com.acerto.payment;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Mercado Pago's credential, from {@code acerto.payments.mercado-pago.*} (ADR-0020). */
@ConfigurationProperties("acerto.payments.mercado-pago")
public record MercadoPagoSettings(String accessToken) {

    /** Leaves the token out, so it cannot end up in a log. */
    @Override
    public String toString() {
        return "MercadoPagoSettings[accessToken=***]";
    }
}
