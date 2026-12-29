-- Mercado Pago creates its own order id, so ours becomes only a reference (ADR-0020).
ALTER TABLE online_payments RENAME COLUMN provider_id TO external_reference;
ALTER TABLE online_payments DROP CONSTRAINT uq_online_payments_provider;
ALTER TABLE online_payments ADD CONSTRAINT uq_online_payments_reference UNIQUE (external_reference);

-- Known once the provider accepts the payment, and used for queries from then on.
ALTER TABLE online_payments ADD COLUMN provider_order_id VARCHAR(64);
-- Until here the provider knew the payment by our own id.
UPDATE online_payments SET provider_order_id = external_reference WHERE pix_code IS NOT NULL OR status = 'PAID';
ALTER TABLE online_payments ADD CONSTRAINT uq_online_payments_order UNIQUE (provider_order_id);
ALTER TABLE online_payments ADD CONSTRAINT ck_online_payments_order
    CHECK (status NOT IN ('PENDING', 'PAID') OR provider_order_id IS NOT NULL);

-- What was sent to the provider, kept because a repeated request must be identical to the first.
ALTER TABLE online_payments ADD COLUMN payer_email VARCHAR(254);
UPDATE online_payments p SET payer_email = u.email FROM users u WHERE u.client_id = p.client_id;
ALTER TABLE online_payments ALTER COLUMN payer_email SET NOT NULL;
