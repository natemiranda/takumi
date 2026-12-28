-- Takumi database schema (PostgreSQL 16).
-- Follows the Database Schema slides of the back end deck. Differences from the slides are marked
-- "ADDED" below so the diagrams can be updated to match.

-- ---------------------------------------------------------------------------
-- Users
-- ---------------------------------------------------------------------------

CREATE TABLE users (
    user_id        uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    -- ADDED: email and password_hash are NULL for a guest. A guest is a user row with no email.
    email          varchar     UNIQUE,
    password_hash  varchar,
    display_name   varchar     NOT NULL,
    avatar_url     text,
    bio            text        NOT NULL DEFAULT '',
    created_at     timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT users_guest_has_no_password CHECK (email IS NOT NULL OR password_hash IS NULL)
);

CREATE TABLE user_settings (
    user_id          uuid    PRIMARY KEY REFERENCES users ON DELETE CASCADE,
    experience_level varchar CHECK (experience_level IN ('BEGINNER', 'EXPERIENCED')),
    dark_mode        boolean,
    text_size        varchar NOT NULL DEFAULT 'NORMAL',
    high_contrast    boolean NOT NULL DEFAULT false,
    reduce_motion    boolean NOT NULL DEFAULT false
);

-- ---------------------------------------------------------------------------
-- Catalog: categories, brands, parts and one spec table per part subclass
-- ---------------------------------------------------------------------------

CREATE TABLE categories (
    category_id     uuid    PRIMARY KEY,
    slug            varchar NOT NULL UNIQUE,
    name            varchar NOT NULL,
    beginner_blurb  text    NOT NULL
);

CREATE TABLE brands (
    brand_id     uuid    PRIMARY KEY,
    name         varchar NOT NULL UNIQUE,
    website_url  varchar
);

CREATE TABLE parts (
    part_id            uuid     PRIMARY KEY,
    category_id        uuid     NOT NULL REFERENCES categories,
    brand_id           uuid     NOT NULL REFERENCES brands,
    part_type          varchar  NOT NULL CHECK (part_type IN ('CPU', 'GPU', 'MOTHERBOARD', 'MEMORY', 'STORAGE',
                                                              'POWER_SUPPLY', 'CASE', 'COOLER', 'FAN', 'MONITOR')),
    name               varchar  NOT NULL,
    model_number       varchar,
    msrp               numeric(10, 2) CHECK (msrp >= 0),
    performance_score  smallint CHECK (performance_score BETWEEN 0 AND 100)
);
CREATE INDEX parts_category_idx ON parts (category_id);

-- Inheritance: one table per subclass. Every part has one parts row, and its specs live in the spec
-- table that matches part_type, linked by the same part_id (PK and FK). Fans and monitors have no
-- spec table because no compatibility rule reads their specs.

CREATE TABLE cpu_specs (
    part_id   uuid     PRIMARY KEY REFERENCES parts ON DELETE CASCADE,
    socket    varchar  NOT NULL,
    cores     smallint NOT NULL,
    threads   smallint NOT NULL,
    tdp_watts smallint NOT NULL,
    has_igpu  boolean  NOT NULL
);

CREATE TABLE motherboard_specs (
    part_id      uuid     PRIMARY KEY REFERENCES parts ON DELETE CASCADE,
    socket       varchar  NOT NULL,
    chipset      varchar  NOT NULL,
    form_factor  varchar  NOT NULL,
    memory_type  varchar  NOT NULL,
    memory_slots smallint NOT NULL,
    m2_slots     smallint NOT NULL
);

CREATE TABLE memory_specs (
    part_id      uuid     PRIMARY KEY REFERENCES parts ON DELETE CASCADE,
    memory_type  varchar  NOT NULL,
    speed_mhz    integer  NOT NULL,
    capacity_gb  integer  NOT NULL,
    module_count smallint NOT NULL
);

CREATE TABLE gpu_specs (
    part_id       uuid     PRIMARY KEY REFERENCES parts ON DELETE CASCADE,
    vram_gb       smallint NOT NULL,
    length_mm     smallint NOT NULL,
    tdp_watts     smallint NOT NULL,
    rec_psu_watts smallint NOT NULL
);

CREATE TABLE storage_specs (
    part_id      uuid    PRIMARY KEY REFERENCES parts ON DELETE CASCADE,
    storage_type varchar NOT NULL,
    interface    varchar NOT NULL,
    capacity_gb  integer NOT NULL
);

CREATE TABLE psu_specs (
    part_id     uuid     PRIMARY KEY REFERENCES parts ON DELETE CASCADE,
    wattage     smallint NOT NULL,
    efficiency  varchar  NOT NULL,
    form_factor varchar  NOT NULL,
    is_modular  boolean  NOT NULL
);

CREATE TABLE cooler_specs (
    part_id      uuid     PRIMARY KEY REFERENCES parts ON DELETE CASCADE,
    cooler_type  varchar  NOT NULL,
    height_mm    smallint NOT NULL,
    radiator_mm  smallint NOT NULL,
    sockets      text[]   NOT NULL
);

CREATE TABLE case_specs (
    part_id      uuid     PRIMARY KEY REFERENCES parts ON DELETE CASCADE,
    max_gpu_mm   smallint NOT NULL,
    max_cooler_mm smallint NOT NULL,
    form_factors text[]   NOT NULL
);

-- ---------------------------------------------------------------------------
-- Listings, prices and prebuilts
-- ---------------------------------------------------------------------------

CREATE TABLE retailers (
    retailer_id uuid    PRIMARY KEY,
    name        varchar NOT NULL UNIQUE,
    base_url    text    NOT NULL,
    logo_url    text
);

CREATE TABLE part_listings (
    listing_id      uuid           PRIMARY KEY,
    part_id         uuid           NOT NULL REFERENCES parts,
    retailer_id     uuid           NOT NULL REFERENCES retailers,
    price           numeric(10, 2) NOT NULL CHECK (price >= 0),
    in_stock        boolean        NOT NULL,
    product_url     text           NOT NULL,
    last_checked_at timestamptz    NOT NULL,
    UNIQUE (part_id, retailer_id)
);

CREATE TABLE price_history (
    listing_id  uuid           NOT NULL REFERENCES part_listings ON DELETE CASCADE,
    recorded_at timestamptz    NOT NULL,
    price       numeric(10, 2) NOT NULL,
    PRIMARY KEY (listing_id, recorded_at)
);

CREATE TABLE prebuilt_pcs (
    prebuilt_id uuid           PRIMARY KEY,
    retailer_id uuid           NOT NULL REFERENCES retailers,
    name        varchar        NOT NULL,
    use_case    varchar        NOT NULL,
    price       numeric(10, 2) NOT NULL CHECK (price >= 0),
    product_url text           NOT NULL
);

CREATE TABLE prebuilt_components (
    prebuilt_id uuid     NOT NULL REFERENCES prebuilt_pcs ON DELETE CASCADE,
    part_id     uuid     NOT NULL REFERENCES parts,
    quantity    smallint NOT NULL DEFAULT 1 CHECK (quantity >= 1),
    PRIMARY KEY (prebuilt_id, part_id)
);

-- ---------------------------------------------------------------------------
-- Builds. build_parts and build_issues only exist inside their build: deleting a build deletes both.
-- ---------------------------------------------------------------------------

CREATE TABLE builds (
    build_id       uuid           PRIMARY KEY,
    user_id        uuid           NOT NULL REFERENCES users ON DELETE CASCADE,
    name           varchar        NOT NULL,
    status         varchar        NOT NULL CHECK (status IN ('DRAFT', 'SAVED', 'PUBLISHED')),
    mode           varchar        NOT NULL CHECK (mode IN ('GUIDED', 'FREE')),
    current_step   smallint       NOT NULL CHECK (current_step BETWEEN 0 AND 6),
    total_price    numeric(10, 2) NOT NULL DEFAULT 0,
    tier           varchar        CHECK (tier IN ('ENTRY_LEVEL', 'MID_RANGE', 'HIGH_END', 'ENTHUSIAST')),
    has_bottleneck boolean        NOT NULL DEFAULT false,
    updated_at     timestamptz    NOT NULL DEFAULT now()
);
CREATE INDEX builds_user_idx ON builds (user_id, updated_at DESC);

CREATE TABLE build_parts (
    build_part_id uuid     PRIMARY KEY,
    build_id      uuid     NOT NULL REFERENCES builds ON DELETE CASCADE,
    part_id       uuid     NOT NULL REFERENCES parts,
    listing_id    uuid     REFERENCES part_listings,
    quantity      smallint NOT NULL DEFAULT 1 CHECK (quantity >= 1),
    slot_label    varchar  NOT NULL,
    -- ADDED: the order parts were added, so "Storage 1" and "Storage 2" keep their numbers.
    position      integer  NOT NULL
);
CREATE INDEX build_parts_build_idx ON build_parts (build_id, position);

CREATE TABLE build_issues (
    issue_id            uuid    PRIMARY KEY,
    build_id            uuid    NOT NULL REFERENCES builds ON DELETE CASCADE,
    part_id             uuid    NOT NULL REFERENCES parts,
    conflicting_part_id uuid    REFERENCES parts,
    type                varchar NOT NULL,
    severity            varchar NOT NULL CHECK (severity IN ('INFO', 'WARNING', 'BLOCKING')),
    message             text    NOT NULL,
    -- ADDED: keeps the issues in the order the engine reported them.
    position            integer NOT NULL
);
CREATE INDEX build_issues_build_idx ON build_issues (build_id);

-- ---------------------------------------------------------------------------
-- Carts and orders. Each cart or order item sets exactly one of listing_id and prebuilt_id.
-- ---------------------------------------------------------------------------

CREATE TABLE carts (
    cart_id    uuid        PRIMARY KEY,
    user_id    uuid        NOT NULL UNIQUE REFERENCES users ON DELETE CASCADE,
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE cart_items (
    cart_item_id uuid     PRIMARY KEY,
    cart_id      uuid     NOT NULL REFERENCES carts ON DELETE CASCADE,
    listing_id   uuid     REFERENCES part_listings,
    prebuilt_id  uuid     REFERENCES prebuilt_pcs,
    quantity     smallint NOT NULL DEFAULT 1 CHECK (quantity >= 1),
    -- ADDED: the order items were added. The cart compatibility check keeps the first of each part.
    position     integer  NOT NULL,
    CONSTRAINT cart_items_one_target CHECK ((listing_id IS NULL) <> (prebuilt_id IS NULL))
);
CREATE INDEX cart_items_cart_idx ON cart_items (cart_id, position);

CREATE TABLE orders (
    order_id  uuid           PRIMARY KEY,
    user_id   uuid           NOT NULL REFERENCES users ON DELETE CASCADE,
    status    varchar        NOT NULL CHECK (status IN ('PLACED', 'REDIRECTED', 'COMPLETED', 'CANCELLED')),
    total     numeric(10, 2) NOT NULL CHECK (total >= 0),
    placed_at timestamptz    NOT NULL DEFAULT now()
);
CREATE INDEX orders_user_idx ON orders (user_id, placed_at DESC);

CREATE TABLE order_items (
    order_item_id uuid           PRIMARY KEY,
    order_id      uuid           NOT NULL REFERENCES orders ON DELETE CASCADE,
    listing_id    uuid           REFERENCES part_listings,
    prebuilt_id   uuid           REFERENCES prebuilt_pcs,
    -- unit_price is copied at checkout and never changes, so later price updates do not touch old orders.
    unit_price    numeric(10, 2) NOT NULL CHECK (unit_price >= 0),
    quantity      smallint       NOT NULL CHECK (quantity >= 1),
    retailer_url  text           NOT NULL,
    -- ADDED: when the user followed this item's retailer link. The order becomes REDIRECTED once every item has.
    redirected_at timestamptz,
    -- ADDED: keeps the items in the order they were in the cart.
    position      integer        NOT NULL,
    CONSTRAINT order_items_one_target CHECK ((listing_id IS NULL) <> (prebuilt_id IS NULL))
);
CREATE INDEX order_items_order_idx ON order_items (order_id);

-- ---------------------------------------------------------------------------
-- Showcase
-- ---------------------------------------------------------------------------

CREATE TABLE showcase_posts (
    post_id     uuid        PRIMARY KEY,
    user_id     uuid        NOT NULL REFERENCES users ON DELETE CASCADE,
    build_id    uuid        NOT NULL UNIQUE REFERENCES builds ON DELETE CASCADE,
    title       varchar     NOT NULL,
    description text        NOT NULL DEFAULT '',
    created_at  timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE showcase_photos (
    photo_id   uuid    PRIMARY KEY,
    post_id    uuid    NOT NULL REFERENCES showcase_posts ON DELETE CASCADE,
    url        text    NOT NULL,
    sort_order integer NOT NULL
);
