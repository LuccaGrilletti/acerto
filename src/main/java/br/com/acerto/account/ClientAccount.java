package br.com.acerto.account;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

/**
 * The client account as the rest of the system sees it (ADR-0001). Callers never touch the ledger
 * storage, so the implementation can change (for example, the event-sourcing experiment) without
 * changing orders or screens. Every method joins the caller's transaction, so an order and its
 * charge commit or roll back together.
 */
public interface ClientAccount {

    /** Appends something the client owes, such as an order. {@code amount} is positive. */
    AccountEntry charge(UUID clientId, BigDecimal amount, String description);

    /** Records money received on {@code paidOn}. {@code amount} is positive; paying more than owed leaves a credit. */
    AccountEntry receivePayment(UUID clientId, BigDecimal amount, PaymentMethod method, LocalDate paidOn,
                                String description);

    /** Corrects the balance: positive increases what the client owes, negative decreases it. */
    AccountEntry adjust(UUID clientId, BigDecimal signedAmount, String reason);

    /**
     * Grants a courtesy or discount of {@code amount} (positive) on the client's balance, shown in the
     * statement with its reason. It may not exceed what the client owes, so it never creates credit.
     */
    AccountEntry grantDiscount(UUID clientId, BigDecimal amount, String reason);

    /**
     * Cancels a charge or discount of the client with the opposite amount, used when an order is
     * cancelled (ADR-0011). Payments and adjustments cannot be reversed: money received stays as
     * credit, and an adjustment is corrected with another. Each entry can be reversed once. An
     * entry of another client is treated as not found.
     */
    AccountEntry reverse(UUID clientId, UUID entryId, String reason);

    /** What the client owes now: positive is a debt, negative a credit. */
    BigDecimal balance(UUID clientId);

    /** Balance and every entry of one client, most recent first. */
    AccountStatement statement(UUID clientId);

    /** Balance of every client that has entries; clients without entries are absent (balance zero). */
    Map<UUID, BigDecimal> balances();
}
