package br.com.acerto.payment;

import br.com.acerto.shared.Money;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Money the provider says it received.
 *
 * @param endToEndId the Pix's identifier in the banking system; null when there is none
 * @param paidAt     business-local time
 */
public record Receipt(BigDecimal amount, String endToEndId, LocalDateTime paidAt) {

    public Receipt {
        amount = Money.requirePositive(amount, "Received amount");
        if (paidAt == null) {
            throw new IllegalArgumentException("Payment time is required");
        }
    }
}
