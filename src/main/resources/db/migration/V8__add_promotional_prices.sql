-- Promotional prices per offering (ADR-0009): override the dish price for that day only, even on a
-- published menu. Null means no promotion for that size.
ALTER TABLE menu_offerings
    ADD COLUMN promo_price_small NUMERIC(10, 2),
    ADD COLUMN promo_price_large NUMERIC(10, 2),
    ADD CONSTRAINT ck_menu_offerings_promo_prices CHECK (
        (promo_price_small IS NULL OR promo_price_small > 0)
        AND (promo_price_large IS NULL OR promo_price_large > 0));

-- The full (list) price when an item was sold at a promotional price; null when sold at list price.
-- Nullable, so existing rows need no UPDATE (order_items is append-only).
ALTER TABLE order_items
    ADD COLUMN list_price NUMERIC(10, 2),
    ADD CONSTRAINT ck_order_items_list_price CHECK (list_price IS NULL OR list_price > 0);
