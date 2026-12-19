-- Client account ledger (ADR-0001, ADR-0004, ADR-0006). Append-only: the balance of a client is
-- SUM(amount), where amount is the signed effect on what the client owes (positive = owes more).
CREATE TABLE account_entries (
    id                  UUID            PRIMARY KEY,
    client_id           UUID            NOT NULL REFERENCES clients (id),
    entry_type          VARCHAR(20)     NOT NULL,
    amount              NUMERIC(10, 2)  NOT NULL,
    description         VARCHAR(255),
    payment_method      VARCHAR(20),
    -- When the fact happened (the informed payment date, or the day it was recorded).
    effective_date      DATE            NOT NULL,
    -- When it was entered in the system. Business-local time, see ADR-0005.
    recorded_at         TIMESTAMP       NOT NULL,
    reverses_entry_id   UUID            REFERENCES account_entries (id),
    -- An entry can be reversed only once.
    CONSTRAINT          uq_account_entries_reverses UNIQUE (reverses_entry_id),
    CONSTRAINT          ck_account_entries_payment_method
        CHECK (payment_method IS NULL OR payment_method IN ('CASH', 'PIX', 'CARD', 'OTHER')),
    -- Each type fixes the sign of the amount and which optional columns it uses.
    -- IS NOT NULL is explicit because a CHECK that evaluates to NULL passes.
    CONSTRAINT          ck_account_entries_shape CHECK (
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
    )
);

CREATE INDEX ix_account_entries_client_date ON account_entries (client_id, effective_date);

-- History is never rewritten: mistakes are fixed with an adjustment or a reversal.
-- Row triggers do not fire on TRUNCATE, which tests use to reset the database.
CREATE FUNCTION reject_account_entry_change() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    RAISE EXCEPTION 'account_entries is append-only: % is not allowed', TG_OP;
END;
$$;

CREATE TRIGGER account_entries_append_only
    BEFORE UPDATE OR DELETE ON account_entries
    FOR EACH ROW EXECUTE FUNCTION reject_account_entry_change();
