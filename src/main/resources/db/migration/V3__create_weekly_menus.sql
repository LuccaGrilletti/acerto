CREATE TABLE weekly_menus (
    id              UUID            PRIMARY KEY,
    week_start      DATE            NOT NULL,
    status          VARCHAR(20)     NOT NULL,
    CONSTRAINT      uq_weekly_menus_week_start UNIQUE (week_start),
    CONSTRAINT      ck_weekly_menus_week_start_monday CHECK (EXTRACT(ISODOW FROM week_start) = 1),
    CONSTRAINT      ck_weekly_menus_status CHECK (status IN ('DRAFT', 'PUBLISHED'))
);

-- A dish offered on one day of a weekly menu, sold from fixed stock or by pre-order.
-- Times are business-local (the business runs in a single time zone), see ADR-0005.
CREATE TABLE menu_offerings (
    id              UUID            PRIMARY KEY,
    weekly_menu_id  UUID            NOT NULL REFERENCES weekly_menus (id) ON DELETE CASCADE,
    offering_date   DATE            NOT NULL,
    dish_id         UUID            NOT NULL REFERENCES dishes (id),
    sale_mode       VARCHAR(20)     NOT NULL,
    small_quantity  INTEGER,
    large_quantity  INTEGER,
    order_deadline  TIMESTAMP,
    CONSTRAINT      uq_menu_offerings_day_dish UNIQUE (weekly_menu_id, offering_date, dish_id),
    -- IS NOT NULL is explicit because a CHECK that evaluates to NULL passes.
    CONSTRAINT      ck_menu_offerings_sale_mode CHECK (
        (sale_mode = 'STOCK'
            AND small_quantity IS NOT NULL AND large_quantity IS NOT NULL
            AND small_quantity >= 0 AND large_quantity >= 0
            AND small_quantity + large_quantity > 0
            AND order_deadline IS NULL)
        OR
        (sale_mode = 'PRE_ORDER'
            AND small_quantity IS NULL AND large_quantity IS NULL
            AND order_deadline IS NOT NULL
            AND order_deadline < offering_date + 1)
    )
);

CREATE INDEX ix_menu_offerings_dish ON menu_offerings (dish_id);
