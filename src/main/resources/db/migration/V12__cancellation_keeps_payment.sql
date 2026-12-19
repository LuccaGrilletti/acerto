-- From ADR-0011 on, cancelling an order reverses its charge (always) and never its payment: money
-- received stays with the client as credit. NOT VALID applies the rules to new rows only, so
-- cancellations recorded under ADR-0008 keep their history; the table is append-only.
ALTER TABLE order_cancellations
    ADD CONSTRAINT ck_order_cancellations_charge_reversed CHECK (charge_reversal_id IS NOT NULL) NOT VALID;

ALTER TABLE order_cancellations
    ADD CONSTRAINT ck_order_cancellations_payment_kept CHECK (payment_reversal_id IS NULL) NOT VALID;
