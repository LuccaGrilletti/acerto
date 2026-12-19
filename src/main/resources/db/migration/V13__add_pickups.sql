-- Pickup confirmations (ADR-0012): the customer says "Retirei", or the admin settles an order the
-- customer left without answer after the deadline. One per order, append-only like orders.
CREATE TABLE order_pickups (
    id              UUID            PRIMARY KEY,
    order_id        UUID            NOT NULL REFERENCES orders (id),
    confirmed_by    VARCHAR(10)     NOT NULL,
    confirmed_at    TIMESTAMP       NOT NULL,
    CONSTRAINT      uq_order_pickups_order UNIQUE (order_id),
    CONSTRAINT      ck_order_pickups_confirmed_by CHECK (confirmed_by IN ('CLIENT', 'ADMIN'))
);

CREATE TRIGGER order_pickups_append_only
    BEFORE UPDATE OR DELETE ON order_pickups
    FOR EACH ROW EXECUTE FUNCTION reject_row_change();

-- Customers may now cancel their own orders; earlier cancellations were all made by the admin.
-- Adding a column with a default writes no row, so the append-only trigger does not fire.
ALTER TABLE order_cancellations
    ADD COLUMN cancelled_by VARCHAR(10) NOT NULL DEFAULT 'ADMIN'
        CONSTRAINT ck_order_cancellations_cancelled_by CHECK (cancelled_by IN ('CLIENT', 'ADMIN'));
