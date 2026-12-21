-- Customers now place orders themselves (ADR-0013); earlier orders were all placed by the admin.
-- Adding a column with a default writes no row, so the append-only trigger does not fire.
ALTER TABLE orders
    ADD COLUMN placed_by VARCHAR(10) NOT NULL DEFAULT 'ADMIN'
        CONSTRAINT ck_orders_placed_by CHECK (placed_by IN ('CLIENT', 'ADMIN'));
