-- Discounts and courtesies (ADR-0009): a ledger entry of their own, always lowering what the client
-- owes, always with a reason, visible in the statement. Constraint changes are DDL, so the
-- append-only trigger (which guards row UPDATE/DELETE) is not involved.
ALTER TABLE account_entries DROP CONSTRAINT ck_account_entries_shape;

ALTER TABLE account_entries ADD CONSTRAINT ck_account_entries_shape CHECK (
    (entry_type = 'CHARGE'
        AND amount > 0 AND description IS NOT NULL
        AND payment_method IS NULL AND reverses_entry_id IS NULL)
    OR
    (entry_type = 'PAYMENT'
        AND amount < 0 AND payment_method IS NOT NULL
        AND reverses_entry_id IS NULL)
    OR
    (entry_type = 'ADJUSTMENT'
        AND amount <> 0 AND description IS NOT NULL
        AND payment_method IS NULL AND reverses_entry_id IS NULL)
    OR
    (entry_type = 'REVERSAL'
        AND amount <> 0 AND description IS NOT NULL
        AND payment_method IS NULL AND reverses_entry_id IS NOT NULL)
    OR
    (entry_type = 'DISCOUNT'
        AND amount < 0 AND description IS NOT NULL
        AND payment_method IS NULL AND reverses_entry_id IS NULL)
);

-- A discount given on a specific order. The ledger stays unaware of orders; the order side keeps
-- the link, like it does for the charge and payment.
CREATE TABLE order_discounts (
    id              UUID            PRIMARY KEY,
    order_id        UUID            NOT NULL REFERENCES orders (id),
    entry_id        UUID            NOT NULL REFERENCES account_entries (id),
    amount          NUMERIC(10, 2)  NOT NULL,
    reason          VARCHAR(200)    NOT NULL,
    granted_at      TIMESTAMP       NOT NULL,
    CONSTRAINT      uq_order_discounts_entry UNIQUE (entry_id),
    CONSTRAINT      ck_order_discounts_amount CHECK (amount > 0)
);

CREATE INDEX ix_order_discounts_order ON order_discounts (order_id);

CREATE TRIGGER order_discounts_append_only
    BEFORE UPDATE OR DELETE ON order_discounts
    FOR EACH ROW EXECUTE FUNCTION reject_row_change();
