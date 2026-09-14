-- stock_balance_reserved_not_exceeding_on_hand (V9) is dropped, not adjusted. It was correct only
-- because quantity_reserved was hard-wired to 0 (V9's own comment: "defaults to and stays 0 in
-- this slice"); the moment this migration's reservation mechanism writes to that column it refuses
-- consume() itself (reserved must be decremented before or atomically with the ISSUE that lowers
-- on_hand — proven live, during plan 11's design review, that posting the ISSUE first trips this
-- exact constraint), refuses an ordinary wastage/damage adjustment on any product with an open
-- order, and silently defeats warehouse.allow_negative_stock the instant any reservation exists
-- (GREATEST(on_hand, 0) pins the ceiling to 0 once reserved > 0 — also proven live, on a
-- negative-stock-permitted warehouse). "Reserved can't exceed on-hand" is re-enforced single-layer,
-- in ReservationService.reserve() only — the identical reasoning V9 already used and documented for
-- the negative-stock check itself. stock_balance_reserved_not_negative (quantity_reserved >= 0) is
-- unaffected and stays.
ALTER TABLE inventory.stock_balance DROP CONSTRAINT stock_balance_reserved_not_exceeding_on_hand;

-- ---------------------------------------------------------------- stock_reservation
--
-- A hold against on-hand stock, not a ledger row: mutable, @Version, never forbid_mutation'd —
-- a reservation's whole point is to change state (ACTIVE -> CONSUMED/RELEASED/EXPIRED), the same
-- shape as Batch, not a member of rule 3's append-only list (journal_entry, journal_line,
-- stock_movement, audit_log, payment_allocation).
--
-- batch_id defaults to the nil uuid for an untracked product, matching stock_balance's own
-- convention (spec §7.3) — and carries NO foreign key. A real FK against inventory.batch(id)
-- cannot be satisfied by the nil sentinel: no such row exists, none is seeded, and
-- stock_balance/stock_movement (V9) both already carry this identical default with no FK for
-- exactly that reason — proven directly during plan 11's design review, applying a REFERENCES
-- clause here fails every untracked-product insert with a live 23503. Match the sibling tables.
--
-- source_doc_line_id is what makes reserve() idempotent and FEFO splits attributable to one order
-- line. Without it, one reserve() call that FEFO splits across two batches is indistinguishable, at
-- the database, from two different order lines reserved independently — both are just two rows
-- sharing (source_doc_type, source_doc_id). Proven directly: a partial unique index on the columns
-- without source_doc_line_id fails to build against ordinary FEFO-split data; the identical index
-- WITH it builds clean and correctly refuses a replayed reserve().

CREATE TABLE inventory.stock_reservation
(
    id                 uuid PRIMARY KEY      DEFAULT uuidv7(),
    warehouse_id       uuid          NOT NULL,
    product_id         uuid          NOT NULL,
    batch_id           uuid          NOT NULL DEFAULT '00000000-0000-0000-0000-000000000000',
    quantity           numeric(19, 6) NOT NULL,
    -- How much of `quantity` has been drawn down by consume() so far — what's still owed to
    -- stock_balance.quantity_reserved is (quantity - quantity_consumed). Kept separate from
    -- `quantity` itself (rather than decrementing quantity in place) so `quantity` always answers
    -- "how much was this hold originally for," and so quantity's own CHECK (> 0) never has to
    -- tolerate a row that has been fully consumed down to zero.
    quantity_consumed  numeric(19, 6) NOT NULL DEFAULT 0,
    source_doc_type    varchar(50)   NOT NULL,
    source_doc_id      uuid          NOT NULL,
    source_doc_line_id uuid          NOT NULL,
    status             varchar(20)   NOT NULL DEFAULT 'ACTIVE',
    expires_at         timestamptz   NOT NULL,

    created_at         timestamptz   NOT NULL DEFAULT now(),
    created_by         uuid,
    updated_at         timestamptz   NOT NULL DEFAULT now(),
    updated_by         uuid,
    version            bigint        NOT NULL DEFAULT 0,

    CONSTRAINT stock_reservation_quantity_positive CHECK (quantity > 0),
    CONSTRAINT stock_reservation_quantity_consumed_valid
        CHECK (quantity_consumed >= 0 AND quantity_consumed <= quantity),
    CONSTRAINT stock_reservation_status_valid
        CHECK (status IN ('ACTIVE', 'CONSUMED', 'RELEASED', 'EXPIRED'))
);

-- Refuses a replayed/duplicated reserve() for the same order line + batch while a hold is still
-- open (rule 13/14's idempotency discipline, which reserve() otherwise has no guard for at all);
-- legitimate re-reservation after a release is unaffected because the old row is no longer ACTIVE.
CREATE UNIQUE INDEX stock_reservation_line_once_idx ON inventory.stock_reservation
    (source_doc_type, source_doc_id, source_doc_line_id, batch_id) WHERE status = 'ACTIVE';

-- Document -> reservations traceability (spec §7.4), line-aware.
CREATE INDEX stock_reservation_source_doc_idx
    ON inventory.stock_reservation (source_doc_type, source_doc_id, source_doc_line_id);

-- Sweep query (status='ACTIVE' AND expires_at < now()). status is the whole predicate, not a key
-- column: inside a partial index whose predicate already pins status='ACTIVE', a status key column
-- has exactly one possible value — measured, during plan 11's design review, at ~30% of the index's
-- size for a column Postgres never used in the resulting plan (Index Cond was on expires_at alone).
CREATE INDEX stock_reservation_status_expires_idx
    ON inventory.stock_reservation (expires_at) WHERE status = 'ACTIVE';

-- Backs GET /inventory/reservations?warehouseId=&productId=&status=ACTIVE and the
-- reservation-vs-balance reconciliation test. Measured during plan 11's design review: without this
-- index both queries scan every ACTIVE row system-wide and discard most of it at the heap — a cost
-- that grows with live order volume for an endpoint meant to return one page. With it: index-only,
-- single-digit buffers.
CREATE INDEX stock_reservation_warehouse_active_idx ON inventory.stock_reservation
    (warehouse_id, product_id, created_at DESC) WHERE status = 'ACTIVE';
