-- Payments made online by customers (ADR-0019). Apart from the ledger: a row here is an attempt,
-- and only a confirmed one has a ledger entry. Unlike the ledger, rows change as the payment moves on.
CREATE TABLE online_payments (
    id                  UUID            PRIMARY KEY,
    client_id           UUID            NOT NULL REFERENCES clients (id),
    method              VARCHAR(20)     NOT NULL,
    -- What the customer was asked to pay.
    amount              NUMERIC(10, 2)  NOT NULL,
    -- Chosen by Acerto before calling the provider, so a lost response can be queried.
    provider_id         VARCHAR(64)     NOT NULL,
    status              VARCHAR(20)     NOT NULL,
    -- The Pix "copia e cola", known once the provider accepts the payment.
    pix_code            VARCHAR(512),
    -- What really arrived, which is what the ledger gets.
    received_amount     NUMERIC(10, 2),
    -- The Pix's own identifier in the banking system.
    end_to_end_id       VARCHAR(64),
    account_entry_id    UUID            REFERENCES account_entries (id),
    -- Business-local times, see ADR-0005.
    created_at          TIMESTAMP       NOT NULL,
    expires_at          TIMESTAMP       NOT NULL,
    paid_at             TIMESTAMP,
    CONSTRAINT          uq_online_payments_provider UNIQUE (method, provider_id),
    CONSTRAINT          uq_online_payments_end_to_end UNIQUE (end_to_end_id),
    -- One entry belongs to one payment. A payment crediting twice is prevented by the row lock.
    CONSTRAINT          uq_online_payments_entry UNIQUE (account_entry_id),
    CONSTRAINT          ck_online_payments_method CHECK (method IN ('PIX', 'CARD')),
    CONSTRAINT          ck_online_payments_status
        CHECK (status IN ('CREATED', 'PENDING', 'PAID', 'EXPIRED', 'FAILED')),
    CONSTRAINT          ck_online_payments_amount CHECK (amount > 0),
    CONSTRAINT          ck_online_payments_expiry CHECK (expires_at > created_at),
    CONSTRAINT          ck_online_payments_pix_code
        CHECK (status <> 'PENDING' OR method <> 'PIX' OR pix_code IS NOT NULL),
    -- Paid means there is money and a ledger entry, and nothing else has them.
    CONSTRAINT          ck_online_payments_paid CHECK (
        (status = 'PAID'
            AND received_amount IS NOT NULL AND received_amount > 0
            AND account_entry_id IS NOT NULL AND paid_at IS NOT NULL)
        OR
        (status <> 'PAID'
            AND received_amount IS NULL AND end_to_end_id IS NULL
            AND account_entry_id IS NULL AND paid_at IS NULL)
    )
);

CREATE INDEX ix_online_payments_client ON online_payments (client_id, created_at);

-- The job looks for these every few seconds.
CREATE INDEX ix_online_payments_open ON online_payments (created_at) WHERE status IN ('CREATED', 'PENDING');
