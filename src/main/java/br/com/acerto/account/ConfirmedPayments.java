package br.com.acerto.account;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * The way into the ledger for money a payment provider confirmed (ADR-0019). Nobody is logged in
 * when that happens, so there is no role to check: the caller must have asked the provider first.
 * Kept apart from {@link ClientAccount}, where recording a payment stays an admin's action.
 * Never call it from a controller.
 */
public interface ConfirmedPayments {

    /**
     * Appends the payment. Requires the caller's transaction, the one that also marks the online
     * payment as paid, so neither can happen without the other.
     */
    AccountEntry record(UUID clientId, BigDecimal amount, PaymentMethod method, LocalDate paidOn, String description);
}
