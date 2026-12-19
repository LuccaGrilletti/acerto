CREATE TABLE dishes (
    id              UUID            PRIMARY KEY,
    name            VARCHAR(120)    NOT NULL,
    description     VARCHAR(500),
    price_small     NUMERIC(10, 2)  NOT NULL,
    price_large     NUMERIC(10, 2)  NOT NULL,
    active          BOOLEAN         NOT NULL DEFAULT TRUE,
    CONSTRAINT      ck_dishes_price_small_positive CHECK (price_small > 0),
    CONSTRAINT      ck_dishes_price_large_not_below_small CHECK (price_large >= price_small)
);

-- Case-insensitive: "Nhoque" and "nhoque" are the same dish.
CREATE UNIQUE INDEX uq_dishes_name ON dishes (LOWER(name));

-- Optional modifiers a dish allows. Size (P/G) applies to every dish and is not stored here.
CREATE TABLE dish_options (
    dish_id         UUID            NOT NULL REFERENCES dishes (id) ON DELETE CASCADE,
    dish_option     VARCHAR(30)     NOT NULL,
    PRIMARY KEY (dish_id, dish_option),
    CONSTRAINT      ck_dish_options_value CHECK (dish_option IN ('WITHOUT_BEANS', 'PROTEIN_ONLY'))
);
