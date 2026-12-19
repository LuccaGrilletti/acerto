-- Cancelling an order never touches the order rows (ADR-0007, ADR-0008): it appends a cancellation
-- that points to the ledger reversals it created. A reversal column is null when that entry had
-- already been reversed through the account (for example, a courtesy), so nothing is reversed twice.
CREATE TABLE order_cancellations (
    id                      UUID            PRIMARY KEY,
    order_id                UUID            NOT NULL REFERENCES orders (id),
    reason                  VARCHAR(200)    NOT NULL,
    cancelled_at            TIMESTAMP       NOT NULL,
    charge_reversal_id      UUID            REFERENCES account_entries (id),
    payment_reversal_id     UUID            REFERENCES account_entries (id),
    CONSTRAINT              uq_order_cancellations_order UNIQUE (order_id),
    CONSTRAINT              uq_order_cancellations_charge_reversal UNIQUE (charge_reversal_id),
    CONSTRAINT              uq_order_cancellations_payment_reversal UNIQUE (payment_reversal_id)
);

CREATE TRIGGER order_cancellations_append_only
    BEFORE UPDATE OR DELETE ON order_cancellations
    FOR EACH ROW EXECUTE FUNCTION reject_row_change();
