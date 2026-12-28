package br.com.acerto.payment;

public enum OnlinePaymentStatus {

    /** Saved here; the provider has not answered yet, or its answer was lost. */
    CREATED,
    /** The provider accepted it and waits for the customer. */
    PENDING,
    /** Confirmed by the provider and in the ledger. Final. */
    PAID,
    /** Not paid in time. Not final: money that arrives late still counts (ADR-0019). */
    EXPIRED,
    /** The provider refused to create it. */
    FAILED
}
