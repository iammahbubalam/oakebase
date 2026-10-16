-- The stock count document (core plan 28). A person counts the shelf at one location; the system turns the
-- differences into stock adjustments and one journal entry. A count is a DRAFT while it is being filled in and
-- becomes POSTED (immutable) or CANCELLED. Nothing about a variance is stored while it is a draft: the expected
-- quantity is replayed from the immutable stock ledger as of occurred_at whenever it is shown, so there is no
-- stale figure to drift. At post, what was booked is frozen on the lines - the audit trail of what the books were told.

CREATE TABLE inventory.stock_count
(
    id              uuid PRIMARY KEY     DEFAULT uuidv7(),
    organization_id uuid         NOT NULL,
    count_no        varchar(30)  NOT NULL,
    -- Plain uuids, no foreign key (cross-module): an organization.location id, and the org unit that answered for it
    -- when the count was opened (stamped, never looked up - rule 19).
    location_id     uuid         NOT NULL,
    org_unit_id     uuid,
    status          varchar(12)  NOT NULL DEFAULT 'DRAFT',
    -- When the shelf was looked at, in the business (rule 9). The variance is measured against the book quantity at
    -- this moment, so sales made after it do not distort the count.
    occurred_at     timestamptz  NOT NULL,
    memo            varchar(500),
    -- Set whenever the sheet is replaced: lines are an inverse collection, so editing them alone would not change the
    -- version, and a stale If-Match would be accepted. A real column that really changes keeps optimistic locking honest.
    sheet_edited_at timestamptz,
    posted_at       timestamptz,
    posted_by       uuid,

    created_at      timestamptz  NOT NULL DEFAULT now(),
    created_by      uuid,
    updated_at      timestamptz  NOT NULL DEFAULT now(),
    updated_by      uuid,
    version         bigint       NOT NULL DEFAULT 0,

    CONSTRAINT stock_count_no_unique UNIQUE (organization_id, count_no),
    CONSTRAINT stock_count_status_valid CHECK (status IN ('DRAFT', 'POSTED', 'CANCELLED')),
    -- Posted means posted by someone at some time, and nothing else is.
    CONSTRAINT stock_count_posted_matches_status CHECK (
        (status = 'POSTED') = (posted_at IS NOT NULL) AND (posted_at IS NULL) = (posted_by IS NULL))
);

-- A posted or cancelled count is a record of what the books were told; the database refuses to change or remove it,
-- for every role. (DRAFT -> POSTED / CANCELLED is the one allowed update: OLD.status is still DRAFT then.)
CREATE TRIGGER stock_count_closed_is_immutable
    BEFORE UPDATE OR DELETE
    ON inventory.stock_count
    FOR EACH ROW
    WHEN (OLD.status IN ('POSTED', 'CANCELLED'))
EXECUTE FUNCTION platform.forbid_mutation();

CREATE INDEX stock_count_list_idx     ON inventory.stock_count (organization_id, occurred_at DESC, id DESC);
CREATE INDEX stock_count_location_idx ON inventory.stock_count (location_id, status);

CREATE TABLE inventory.stock_count_line
(
    id               uuid PRIMARY KEY      DEFAULT uuidv7(),
    stock_count_id   uuid           NOT NULL REFERENCES inventory.stock_count (id),
    line_no          smallint       NOT NULL,
    product_id       uuid           NOT NULL,
    batch_id         uuid           NOT NULL DEFAULT '00000000-0000-0000-0000-000000000000',
    -- NULL = not counted yet and skipped at post. An explicit 0 means "I looked and there is none". The difference
    -- is the whole point: an uncounted line must never silently become a loss.
    counted_quantity numeric(19, 6),
    -- The cost of a GAIN, only needed when the balance has no average cost yet (an item found that was never stocked).
    unit_cost        numeric(19, 4),
    -- Why a LOSS happened (WASTAGE, EXPIRY, THEFT...); RECOUNT when absent.
    reason_code      varchar(30),
    -- Frozen at post: the book quantity at occurred_at, the variance posted, and the cost it was posted at.
    expected_quantity numeric(19, 6),
    booked_variance   numeric(19, 6),
    booked_unit_cost  numeric(19, 4),

    -- Deferred: replacing the sheet inserts the new lines and deletes the old ones in one flush, in whatever order the
    -- ORM chooses; the rule is that the sheet is consistent at commit.
    CONSTRAINT stock_count_line_no_unique UNIQUE (stock_count_id, line_no) DEFERRABLE INITIALLY DEFERRED,
    CONSTRAINT stock_count_line_item_unique UNIQUE (stock_count_id, product_id, batch_id) DEFERRABLE INITIALLY DEFERRED,
    CONSTRAINT stock_count_line_counted_not_negative CHECK (counted_quantity IS NULL OR counted_quantity >= 0),
    CONSTRAINT stock_count_line_cost_not_negative CHECK (unit_cost IS NULL OR unit_cost >= 0),
    CONSTRAINT stock_count_line_reason_valid CHECK (reason_code IS NULL OR reason_code IN
        ('RECOUNT', 'OTHER', 'WASTAGE', 'DAMAGE', 'PROCESS_LOSS', 'EXPIRY', 'THEFT'))
);
