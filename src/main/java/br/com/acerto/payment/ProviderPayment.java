package br.com.acerto.payment;

import java.util.Optional;

/**
 * A payment as the provider sees it now.
 *
 * @param pixCode the Pix "copia e cola"
 * @param receipt what was received, empty while nobody paid
 */
public record ProviderPayment(String pixCode, Optional<Receipt> receipt) {
}
