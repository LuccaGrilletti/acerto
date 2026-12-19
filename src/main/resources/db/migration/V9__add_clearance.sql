-- Clearance sale ("saldão", ADR-0009): leftovers of a week's stock offerings move to stock offerings
-- of an empty day, sold at a single P/G price. The source offerings keep only what was ordered, so
-- their stock may now be zero in both sizes; the "at least one meal" rule stays in the domain for
-- offerings being created.
ALTER TABLE menu_offerings ADD COLUMN clearance BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE menu_offerings DROP CONSTRAINT ck_menu_offerings_sale_mode;

ALTER TABLE menu_offerings ADD CONSTRAINT ck_menu_offerings_sale_mode CHECK (
    (sale_mode = 'STOCK'
        AND small_quantity IS NOT NULL AND large_quantity IS NOT NULL
        AND small_quantity >= 0 AND large_quantity >= 0
        AND order_deadline IS NULL)
    OR
    (sale_mode = 'PRE_ORDER'
        AND small_quantity IS NULL AND large_quantity IS NULL
        AND order_deadline IS NOT NULL
        AND order_deadline < offering_date + 1
        AND clearance = FALSE)
);

CREATE INDEX ix_menu_offerings_date ON menu_offerings (offering_date);
