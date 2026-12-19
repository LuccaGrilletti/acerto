-- Orders are immutable once placed (ADR-0007). A future cancellation is recorded apart, so these
-- rows are never updated or deleted. Each order points to the ledger entries it created.
CREATE TABLE orders (
    id                  UUID            PRIMARY KEY,
    client_id           UUID            NOT NULL REFERENCES clients (id),
    delivery_date       DATE            NOT NULL,
    placed_at           TIMESTAMP       NOT NULL,
    charge_entry_id     UUID            NOT NULL REFERENCES account_entries (id),
    -- Present when paid on the spot; null when noted to pay later.
    payment_entry_id    UUID            REFERENCES account_entries (id),
    CONSTRAINT          uq_orders_charge_entry UNIQUE (charge_entry_id),
    CONSTRAINT          uq_orders_payment_entry UNIQUE (payment_entry_id)
);

CREATE INDEX ix_orders_delivery_date ON orders (delivery_date);
CREATE INDEX ix_orders_client ON orders (client_id);

-- Name and unit price are snapshots: later changes to the dish never rewrite an order.
CREATE TABLE order_items (
    id                  UUID            PRIMARY KEY,
    order_id            UUID            NOT NULL REFERENCES orders (id),
    offering_id         UUID            NOT NULL REFERENCES menu_offerings (id),
    dish_name           VARCHAR(120)    NOT NULL,
    meal_size           VARCHAR(10)     NOT NULL,
    quantity            INTEGER         NOT NULL,
    unit_price          NUMERIC(10, 2)  NOT NULL,
    CONSTRAINT          ck_order_items_meal_size CHECK (meal_size IN ('SMALL', 'LARGE')),
    CONSTRAINT          ck_order_items_quantity CHECK (quantity > 0),
    CONSTRAINT          ck_order_items_unit_price CHECK (unit_price > 0)
);

CREATE INDEX ix_order_items_order ON order_items (order_id);
CREATE INDEX ix_order_items_offering ON order_items (offering_id);

CREATE TABLE order_item_options (
    order_item_id       UUID            NOT NULL REFERENCES order_items (id),
    dish_option         VARCHAR(30)     NOT NULL,
    PRIMARY KEY (order_item_id, dish_option),
    CONSTRAINT          ck_order_item_options_value CHECK (dish_option IN ('WITHOUT_BEANS', 'PROTEIN_ONLY'))
);

-- Generic guard for append-only tables. Row triggers do not fire on TRUNCATE (used by tests).
CREATE FUNCTION reject_row_change() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    RAISE EXCEPTION '% is append-only: % is not allowed', TG_TABLE_NAME, TG_OP;
END;
$$;

CREATE TRIGGER orders_append_only
    BEFORE UPDATE OR DELETE ON orders
    FOR EACH ROW EXECUTE FUNCTION reject_row_change();

CREATE TRIGGER order_items_append_only
    BEFORE UPDATE OR DELETE ON order_items
    FOR EACH ROW EXECUTE FUNCTION reject_row_change();

CREATE TRIGGER order_item_options_append_only
    BEFORE UPDATE OR DELETE ON order_item_options
    FOR EACH ROW EXECUTE FUNCTION reject_row_change();
