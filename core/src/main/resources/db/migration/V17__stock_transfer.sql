-- The stock transfer document (core plans 23 and 25). Stock moves between any two locations - a store, a
-- warehouse, a back room - and a transfer is a document that remembers it: a number,
-- who asked, what was sent, what arrived. It moves REQUESTED -> DISPATCHED -> RECEIVED (or is
-- REJECTED / CANCELLED while still only a request).
--
-- The stock itself is never stored here. Dispatch and receiving post ordinary stock_movement rows
-- through the organization's system "In transit" location (TRANSFER_OUT/TRANSFER_IN pairs, and an
-- ADJUSTMENT_OUT with reason TRANSIT_LOSS for a shortage), so the ledger stays the single source of
-- truth and reconciles at every moment. This table is the paperwork and the state machine; before it
-- existed a transfer was just that movement pair, posted in one step with no number and no states.

CREATE TABLE inventory.stock_transfer
(
    id                  uuid PRIMARY KEY     DEFAULT uuidv7(),
    organization_id     uuid        NOT NULL,
    transfer_no         varchar(30) NOT NULL,
    -- Plain uuids, no foreign key (rule: none across modules): organization.location ids.
    from_location_id uuid        NOT NULL,   -- ships
    to_location_id   uuid        NOT NULL,   -- receives
    status              varchar(12) NOT NULL DEFAULT 'REQUESTED',
    -- 'TO' the receiver asked for the stock; 'FROM' the sender pushed it. Display and audit only.
    initiated_by        varchar(4)  NOT NULL,
    occurred_at         timestamptz NOT NULL,   -- when it was requested/sent, in the business
    dispatched_at       timestamptz,
    dispatched_by       uuid,                   -- who put it on the road (updated_by only keeps the last actor)
    received_at         timestamptz,
    received_by         uuid,                   -- who counted it in
    memo                varchar(500),

    created_at          timestamptz NOT NULL DEFAULT now(),
    created_by          uuid,
    updated_at          timestamptz NOT NULL DEFAULT now(),
    updated_by          uuid,
    version             bigint      NOT NULL DEFAULT 0,

    CONSTRAINT stock_transfer_no_unique UNIQUE (organization_id, transfer_no),
    CONSTRAINT stock_transfer_places_differ CHECK (from_location_id <> to_location_id),
    CONSTRAINT stock_transfer_status_valid CHECK (status IN
        ('REQUESTED', 'DISPATCHED', 'RECEIVED', 'REJECTED', 'CANCELLED')),
    CONSTRAINT stock_transfer_initiated_by_valid CHECK (initiated_by IN ('FROM', 'TO')),
    CONSTRAINT stock_transfer_dates_match_status CHECK (
        (status IN ('DISPATCHED', 'RECEIVED') OR dispatched_at IS NULL)
        AND (status = 'RECEIVED' OR received_at IS NULL)),
    -- Business time runs forward: it is sent after it was asked for, and arrives after it was sent.
    CONSTRAINT stock_transfer_dates_in_order CHECK (
        (dispatched_at IS NULL OR dispatched_at >= occurred_at)
        AND (received_at IS NULL OR received_at >= dispatched_at)),
    -- Every step that happened names the person who did it.
    CONSTRAINT stock_transfer_actors_match_steps CHECK (
        (dispatched_at IS NULL) = (dispatched_by IS NULL)
        AND (received_at IS NULL) = (received_by IS NULL))
);

CREATE INDEX stock_transfer_list_idx   ON inventory.stock_transfer (organization_id, occurred_at DESC, id DESC);
CREATE INDEX stock_transfer_from_idx   ON inventory.stock_transfer (from_location_id, occurred_at DESC, id DESC);
CREATE INDEX stock_transfer_to_idx     ON inventory.stock_transfer (to_location_id, occurred_at DESC, id DESC);

CREATE TABLE inventory.stock_transfer_line
(
    id                  uuid PRIMARY KEY      DEFAULT uuidv7(),
    stock_transfer_id   uuid           NOT NULL REFERENCES inventory.stock_transfer (id),
    line_no             smallint       NOT NULL,
    product_id          uuid           NOT NULL,
    batch_id            uuid           NOT NULL DEFAULT '00000000-0000-0000-0000-000000000000',
    -- All three in the product's base unit. A line the sender added at dispatch (a second batch of a
    -- requested product) has requested_quantity = what it sent.
    requested_quantity  numeric(19, 6) NOT NULL,
    dispatched_quantity numeric(19, 6),
    received_quantity   numeric(19, 6),
    -- The sender's moving-average cost at dispatch. What travelled; shown, not re-derived.
    unit_cost           numeric(19, 4),

    CONSTRAINT stock_transfer_line_unique UNIQUE (stock_transfer_id, line_no),
    CONSTRAINT stock_transfer_line_quantities CHECK (
        requested_quantity > 0
        AND (dispatched_quantity IS NULL OR dispatched_quantity >= 0)
        AND (received_quantity IS NULL
             OR (dispatched_quantity IS NOT NULL AND received_quantity >= 0
                 AND received_quantity <= dispatched_quantity)))
);
