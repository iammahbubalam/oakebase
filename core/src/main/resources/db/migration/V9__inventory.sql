-- Inventory — the stock ledger core. Plan: docs/plans/09-inventory.md
--
-- Two tables carry real invariants (stock_movement, stock_balance) and one is master-data-shaped
-- (batch). The ledger is keyed by a LOCATION: the id of an organization.location (core plan 25) — a
-- store, a warehouse, a back room: where stock physically is. No FK from any of them to organization.location
-- or catalog.product — cross-module, plain uuid, no constraint (rule 4); the
-- two id spaces never collide (UUIDv7). Existence, the negative-stock flag and the batch-tracked flag
-- are validated in the service through LocationQuery/ProductQuery.

CREATE SCHEMA IF NOT EXISTS inventory;  -- already declared in V1; CREATE TABLE targets it directly

-- ---------------------------------------------------------------- batch
--
-- Master-data-shaped, not append-only: manufactured_on/expires_on are corrected the way any other
-- master-data field is, and status moves ACTIVE -> EXPIRED (a scheduled check, next plan) or
-- ACTIVE -> BLOCKED (a manual hold, e.g. a recall). No FK to catalog.product (rule 4) — product_id
-- is a plain uuid, validated against ProductQuery.existsAndActive in the service.

CREATE TABLE inventory.batch
(
    id              uuid PRIMARY KEY     DEFAULT uuidv7(),
    product_id      uuid         NOT NULL,
    batch_no        varchar(50)  NOT NULL,
    manufactured_on date,
    expires_on      date,
    status          varchar(20)  NOT NULL DEFAULT 'ACTIVE',

    created_at      timestamptz  NOT NULL DEFAULT now(),
    created_by      uuid,
    updated_at      timestamptz  NOT NULL DEFAULT now(),
    updated_by      uuid,
    version         bigint       NOT NULL DEFAULT 0,

    CONSTRAINT batch_no_unique UNIQUE (product_id, batch_no),
    CONSTRAINT batch_status_valid CHECK (status IN ('ACTIVE', 'EXPIRED', 'BLOCKED')),
    CONSTRAINT batch_expiry_not_before_manufacture
        CHECK (expires_on IS NULL OR manufactured_on IS NULL OR expires_on >= manufactured_on)
);

CREATE INDEX batch_product_expiry_idx ON inventory.batch (product_id, expires_on);

-- ---------------------------------------------------------------- stock_movement
--
-- Append-only, the sole source of truth (spec §8.1). Quantity is SIGNED — positive for the three
-- *_IN/RECEIPT types, negative for the three *_OUT/ISSUE types — enforced below, not left to
-- convention. total_cost is a generated column: quantity and unit_cost determine it completely,
-- and a generated column removes the whole class of bug where the application computes it wrong.
-- No updated_at/@Version — an immutable row must not carry an update path (guide §6.2).

CREATE TABLE inventory.stock_movement
(
    id              uuid PRIMARY KEY      DEFAULT uuidv7(),
    location_id     uuid          NOT NULL,   -- an organization.location id
    -- The org unit that answered for the location when this was posted (its effective org unit, core plan 25):
    -- stamped, never looked up later, so a reorganization changes the future and not this row (rule 19). NULL
    -- for a company that uses no org units.
    org_unit_id     uuid,
    product_id      uuid          NOT NULL,
    -- Never NULL: an untracked product's movements carry the nil-uuid sentinel, exactly as
    -- stock_balance does, so a replay GROUP BY (location_id, product_id, batch_id) joins the two
    -- tables cleanly (test 2). The application only ever writes the sentinel; the DEFAULT is here
    -- so a raw SQL insert cannot break that join by leaving it null.
    batch_id        uuid          NOT NULL DEFAULT '00000000-0000-0000-0000-000000000000',
    quantity        numeric(19, 6) NOT NULL,
    unit_cost       numeric(19, 4) NOT NULL,
    total_cost      numeric(19, 4) GENERATED ALWAYS AS (round(quantity * unit_cost, 4)) STORED,
    movement_type   varchar(20)   NOT NULL,
    -- reason_code is mandatory for the two ADJUSTMENT_* types and null for every other type, where
    -- the source document is the reason. It is the thing a report groups and sums by — WASTAGE
    -- this month, DAMAGE this quarter — so it is a fixed vocabulary, not prose. reason_detail is
    -- always-optional free text elaborating on the code — never a substitute for it.
    reason_code     varchar(30),
    reason_detail   varchar(500),
    source_doc_type varchar(50)   NOT NULL,
    source_doc_id   uuid          NOT NULL,
    occurred_at     timestamptz   NOT NULL,
    created_at      timestamptz   NOT NULL DEFAULT now(),
    created_by      uuid,

    CONSTRAINT stock_movement_quantity_not_zero CHECK (quantity <> 0),
    CONSTRAINT stock_movement_unit_cost_not_negative CHECK (unit_cost >= 0),
    CONSTRAINT stock_movement_type_valid CHECK (movement_type IN
        ('RECEIPT', 'ISSUE', 'ADJUSTMENT_IN', 'ADJUSTMENT_OUT', 'TRANSFER_IN', 'TRANSFER_OUT')),
    CONSTRAINT stock_movement_sign_matches_type CHECK (
        (movement_type IN ('RECEIPT', 'ADJUSTMENT_IN', 'TRANSFER_IN') AND quantity > 0) OR
        (movement_type IN ('ISSUE', 'ADJUSTMENT_OUT', 'TRANSFER_OUT') AND quantity < 0)),
    CONSTRAINT stock_movement_reason_code_required_for_adjustment CHECK (
        movement_type NOT IN ('ADJUSTMENT_IN', 'ADJUSTMENT_OUT') OR reason_code IS NOT NULL),
    -- The fixed vocabulary itself, and which half of it belongs to which direction. RECOUNT and
    -- OTHER are the two reasons a count can go either way; everything else is one-directional.
    -- TRANSIT_LOSS is written by a transfer's receiving, never chosen by a person: what was
    -- dispatched but did not arrive, taken out of the in-transit location citing the transfer.
    CONSTRAINT stock_movement_reason_code_valid CHECK (reason_code IS NULL OR reason_code IN (
        'WASTAGE', 'DAMAGE', 'PROCESS_LOSS', 'EXPIRY', 'THEFT',
        'OPENING_BALANCE', 'CUSTOMER_RETURN', 'RECOUNT', 'TRANSIT_LOSS', 'OTHER')),
    CONSTRAINT stock_movement_reason_code_matches_direction CHECK (
        reason_code IS NULL OR
        (movement_type = 'ADJUSTMENT_OUT' AND reason_code IN
            ('WASTAGE', 'DAMAGE', 'PROCESS_LOSS', 'EXPIRY', 'THEFT', 'RECOUNT', 'TRANSIT_LOSS', 'OTHER')) OR
        (movement_type = 'ADJUSTMENT_IN' AND reason_code IN
            ('OPENING_BALANCE', 'CUSTOMER_RETURN', 'RECOUNT', 'OTHER')))
);

CREATE INDEX stock_movement_ledger_idx
    ON inventory.stock_movement (location_id, product_id, occurred_at);
-- (no org_unit index: nothing reads movements by org unit yet; the column is what cannot be added later. Add the
-- index with the report that needs it.)
-- CREATE INDEX stock_movement_org_unit_idx ON inventory.stock_movement (org_unit_id, occurred_at DESC)
--     WHERE org_unit_id IS NOT NULL;

-- The GET /movements page: filtered by location, ordered by business time then id as tiebreak,
-- walked as a keyset (occurred_at, id) < (?, ?). Distinct from the ledger index above, whose
-- product_id in the middle a stock-point-only page cannot skip past.
CREATE INDEX stock_movement_page_idx
    ON inventory.stock_movement (location_id, occurred_at DESC, id DESC);
CREATE INDEX stock_movement_source_doc_idx
    ON inventory.stock_movement (source_doc_type, source_doc_id);
-- Serves "total wastage value this quarter" and similar. Partial: most movements have no
-- reason_code at all, so indexing only the rows that do keeps this cheap on a table spec §7.4
-- already expects to grow without bound.
CREATE INDEX stock_movement_reason_code_idx
    ON inventory.stock_movement (reason_code, occurred_at) WHERE reason_code IS NOT NULL;

CREATE TRIGGER stock_movement_append_only
    BEFORE UPDATE OR DELETE
    ON inventory.stock_movement
    FOR EACH ROW
EXECUTE FUNCTION platform.forbid_mutation();

-- ---------------------------------------------------------------- stock_balance
--
-- Derived, rebuildable by replaying stock_movement (spec §8.2 — test 2 is exactly this claim).
-- Composite PK, not a uuidv7 id: this row's identity IS the (location, product, batch) triple.
-- batch_id defaults to the nil uuid, never NULL, for an untracked product — NULL in a primary key
-- does not give the uniqueness this table needs (spec §7.3's own stated reason). quantity_reserved
-- defaults to and stays 0 in this slice; the column exists now so the next plan's reservations
-- migrate onto it as an UPDATE, not a schema change.

CREATE TABLE inventory.stock_balance
(
    location_id       uuid          NOT NULL,   -- an organization.location id
    product_id        uuid          NOT NULL,
    batch_id          uuid          NOT NULL DEFAULT '00000000-0000-0000-0000-000000000000',
    quantity_on_hand  numeric(19, 6) NOT NULL DEFAULT 0,
    quantity_reserved numeric(19, 6) NOT NULL DEFAULT 0,
    avg_unit_cost     numeric(19, 4) NOT NULL DEFAULT 0,
    total_value       numeric(19, 4)
        GENERATED ALWAYS AS (round(quantity_on_hand * avg_unit_cost, 4)) STORED,
    version           bigint        NOT NULL DEFAULT 0,

    PRIMARY KEY (location_id, product_id, batch_id),
    CONSTRAINT stock_balance_reserved_not_negative CHECK (quantity_reserved >= 0),
    -- Reserved never exceeds the stock actually available to reserve against. GREATEST(…, 0) is
    -- load-bearing, not cosmetic: a location with allow_negative_stock = true legitimately drives
    -- quantity_on_hand below zero, and a plain `quantity_reserved <= quantity_on_hand` would then
    -- read `0 <= -5` and reject the write — turning the per-stock-point negative-stock policy into a
    -- policy nothing can actually use. On-hand going negative is still NOT enforced here: that
    -- needs the location's flag (inventory.location_setting), a different module's schema a CHECK cannot reach.
    -- Single-layer, in StockBalance.issue().
    CONSTRAINT stock_balance_reserved_not_exceeding_on_hand
        CHECK (quantity_reserved <= GREATEST(quantity_on_hand, 0)),
    CONSTRAINT stock_balance_avg_cost_not_negative CHECK (avg_unit_cost >= 0)
);

-- On-hand of one product across every location — the query a sales availability check and a
-- reorder report will both need. No caller yet: it lands with StockAvailabilityQuery's
-- cross-stock-point method, which arrives with sales (Phase 5). Kept now rather than added later
-- because spec §7.4 names it and a partial index over only in-stock rows costs almost nothing.
CREATE INDEX stock_balance_available_idx
    ON inventory.stock_balance (product_id) WHERE quantity_on_hand > 0;

-- ---------------------------------------------------------------- location_setting
--
-- What inventory decides per location, kept in inventory's own schema (core plan 25): organization stays
-- small, and every later module (sales, POS, production) keeps its own per-location settings the same way.
-- A location with no row has the defaults: today only "negative stock is not allowed". The id is the
-- organization.location id, a plain uuid with no constraint (cross-module, rule 4).

CREATE TABLE inventory.location_setting
(
    location_id          uuid PRIMARY KEY,
    allow_negative_stock boolean     NOT NULL DEFAULT false,

    created_at           timestamptz NOT NULL DEFAULT now(),
    created_by           uuid,
    updated_at           timestamptz NOT NULL DEFAULT now(),
    updated_by           uuid,
    version              bigint      NOT NULL DEFAULT 0
);

COMMENT ON COLUMN inventory.location_setting.allow_negative_stock IS
    'Default deny: an issue that would drive on-hand below zero is rejected by the StockBalance aggregate. '
        'A collection point receiving before the paperwork catches up may be switched to allow it.';

