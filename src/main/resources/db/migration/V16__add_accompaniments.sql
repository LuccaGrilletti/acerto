-- Accompaniments of a dish (ADR-0018): without a price it comes with the dish and can be left out;
-- with a price it is an extra the customer adds.
CREATE TABLE dish_accompaniments (
    dish_id         UUID            NOT NULL REFERENCES dishes (id),
    name            VARCHAR(60)     NOT NULL,
    price           NUMERIC(10, 2),
    PRIMARY KEY (dish_id, name),
    CONSTRAINT      ck_dish_accompaniments_price CHECK (price IS NULL OR price > 0)
);

CREATE UNIQUE INDEX uq_dish_accompaniments_name ON dish_accompaniments (dish_id, lower(name));

-- What an order item changed: left out (no price) or added (with the price charged per meal).
-- Name and price are snapshots, like the ones of the dish.
CREATE TABLE order_item_accompaniments (
    order_item_id   UUID            NOT NULL REFERENCES order_items (id),
    name            VARCHAR(60)     NOT NULL,
    price           NUMERIC(10, 2),
    PRIMARY KEY (order_item_id, name),
    CONSTRAINT      ck_order_item_accompaniments_price CHECK (price IS NULL OR price > 0)
);

CREATE TRIGGER order_item_accompaniments_append_only
    BEFORE UPDATE OR DELETE ON order_item_accompaniments
    FOR EACH ROW EXECUTE FUNCTION reject_row_change();
