CREATE SCHEMA IF NOT EXISTS sales;

-- ---------------------------------------------------------------- sales_order
--
-- Only SalesOrder has a draft/confirm lifecycle in this module — the direct mirror of
-- purchasing.purchase_order (plan 12's own "Why"), for the identical reason: Delivery/SalesInvoice/
-- CustomerReceipt are each created-and-posted in one transaction, no draft state of their own.
--
-- Plan 14: one universal system, not a separate "instant sale" table. A walk-in cash sale and a
-- multi-day institutional order produce identical rows here — QuickSaleService just drives
-- create -> confirm -> deliver -> invoice back-to-back in one transaction instead of a human
-- calling each endpoint separately over days. source_template_id is traceability only: nothing
-- reads or writes it automatically, and no invariant depends on it (plan 14's "Why" on recurring
-- customers — the template is a manual prefill, never a scheduler).

CREATE TABLE sales.sales_order
(
    id                 uuid PRIMARY KEY     DEFAULT uuidv7(),
    organization_id    uuid          NOT NULL,
    branch_id          uuid          NOT NULL,
    warehouse_id       uuid          NOT NULL,
    customer_id        uuid          NOT NULL,
    source_template_id uuid,
    order_no           varchar(30)   NOT NULL,
    status             varchar(20)   NOT NULL DEFAULT 'DRAFT',
    occurred_at        timestamptz   NOT NULL,
    memo               varchar(500),

    created_at         timestamptz   NOT NULL DEFAULT now(),
    created_by         uuid,
    updated_at         timestamptz   NOT NULL DEFAULT now(),
    updated_by         uuid,
    version            bigint        NOT NULL DEFAULT 0,

    CONSTRAINT sales_order_no_unique UNIQUE (organization_id, order_no),
    CONSTRAINT sales_order_status_valid CHECK (
        status IN ('DRAFT', 'CONFIRMED', 'PARTIALLY_DELIVERED', 'DELIVERED', 'CLOSED', 'CANCELLED')
    )
    -- No currency_code: multi-currency is out of scope project-wide (CLAUDE.md).
);

CREATE INDEX sales_order_org_occurred_idx
    ON sales.sales_order (organization_id, occurred_at DESC, id DESC);
CREATE INDEX sales_order_org_status_occurred_idx
    ON sales.sales_order (organization_id, status, occurred_at DESC, id DESC);
CREATE INDEX sales_order_customer_idx ON sales.sales_order (customer_id);

CREATE TABLE sales.sales_order_line
(
    id                 uuid PRIMARY KEY      DEFAULT uuidv7(),
    sales_order_id     uuid           NOT NULL REFERENCES sales.sales_order (id),
    line_no            smallint       NOT NULL,
    product_id         uuid           NOT NULL,
    uom_id             uuid           NOT NULL,
    -- Both in the product's BASE unit, always — uom_id is display-only, converted once at creation
    -- via UomConverter.convert, mirroring purchase_order_line's own reasoning exactly (comparing
    -- ordered/delivered across two different units is the spurious over-fulfillment bug plan 12
    -- already found and fixed on the receiving side).
    ordered_quantity   numeric(19, 6) NOT NULL,
    delivered_quantity numeric(19, 6) NOT NULL DEFAULT 0,
    unit_price         numeric(19, 4) NOT NULL,
    -- The quote as the customer placed it, in uom_id: every amount this line bills is derived from
    -- these, rounded once (plan 15). ordered_quantity/unit_price above are the base-unit view, and
    -- unit_price is rounded to money scale — deriving amounts from it billed 3 DOZEN @ 100 as 299.9988.
    entered_quantity   numeric(19, 6) NOT NULL,
    entered_unit_price numeric(19, 4) NOT NULL,

    created_at         timestamptz    NOT NULL DEFAULT now(),
    updated_at         timestamptz    NOT NULL DEFAULT now(),
    version            bigint         NOT NULL DEFAULT 0,

    CONSTRAINT sales_order_line_unique UNIQUE (sales_order_id, line_no),
    CONSTRAINT sales_order_line_entered_quantity_positive CHECK (entered_quantity > 0),
    CONSTRAINT sales_order_line_entered_price_not_negative CHECK (entered_unit_price >= 0),
    -- Makes a cross-order delivery_line reference structurally impossible — see delivery_line below.
    CONSTRAINT sales_order_line_id_order_unique UNIQUE (id, sales_order_id),
    CONSTRAINT sales_order_line_ordered_positive CHECK (ordered_quantity > 0),
    CONSTRAINT sales_order_line_delivered_not_negative CHECK (delivered_quantity >= 0),
    CONSTRAINT sales_order_line_unit_price_not_negative CHECK (unit_price >= 0)
    -- Deliberately NOT also `delivered_quantity <= ordered_quantity` as a CHECK — proven worthless
    -- under an unlocked read-modify-write race and actively wrong once Delivery.reverse() needs to
    -- lower delivered_quantity. Enforced single-layer, in the aggregate, under the SalesOrder row
    -- lock (SalesOrderRepository.findForUpdate) — purchase_order_line's own already-proven lesson.
);

-- No separate (sales_order_id) index: sales_order_line_unique leads with it (DoD §5).

-- ---------------------------------------------------------------- delivery
--
-- Append-only, journal_entry's shape, with the same correction path as goods_receipt: a mis-keyed
-- delivery is fixed by a reversing Delivery (reversal_of_id), never an edit, so
-- sales_order_line.delivered_quantity capacity is genuinely given back, not permanently stranded.

CREATE TABLE sales.delivery
(
    id              uuid PRIMARY KEY DEFAULT uuidv7(),
    organization_id uuid        NOT NULL,
    branch_id       uuid        NOT NULL,
    warehouse_id    uuid        NOT NULL,
    -- Derived from sales_order.customer_id by the service, not accepted from the caller — a
    -- delivery header must not be able to disagree with its own order about who it's for.
    customer_id     uuid        NOT NULL,
    sales_order_id  uuid        NOT NULL REFERENCES sales.sales_order (id),
    delivery_no     varchar(30) NOT NULL,
    reversal_of_id  uuid        REFERENCES sales.delivery (id),
    occurred_at     timestamptz NOT NULL,
    memo            varchar(500),

    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      uuid,

    CONSTRAINT delivery_no_unique UNIQUE (organization_id, delivery_no),
    -- The other half of the cross-order integrity fix — see delivery_line.
    CONSTRAINT delivery_id_order_unique UNIQUE (id, sales_order_id)
);

CREATE INDEX delivery_order_idx ON sales.delivery (sales_order_id);

-- One reversal per delivery, ever — journal_entry_reversal_once_idx's exact shape (V10).
CREATE UNIQUE INDEX delivery_reversal_once_idx
    ON sales.delivery (reversal_of_id) WHERE reversal_of_id IS NOT NULL;

CREATE TRIGGER delivery_append_only BEFORE UPDATE OR DELETE ON sales.delivery
    FOR EACH ROW EXECUTE FUNCTION platform.forbid_mutation();

CREATE TABLE sales.delivery_line
(
    id                  uuid PRIMARY KEY DEFAULT uuidv7(),
    delivery_id         uuid           NOT NULL,
    -- Denormalized from the parent delivery, deliberately — what makes the composite FK below
    -- possible (goods_receipt_line's own exact reasoning).
    sales_order_id      uuid           NOT NULL,
    sales_order_line_id uuid           NOT NULL,
    line_no             smallint       NOT NULL,
    product_id          uuid           NOT NULL,
    uom_id              uuid           NOT NULL,
    -- Never NULL — the nil-uuid sentinel, matching every other batch_id column in the codebase.
    batch_id            uuid           NOT NULL DEFAULT '00000000-0000-0000-0000-000000000000',
    -- Already in the product's base unit here — converted once, by the service. uom_id above is
    -- display-only, never compared against sales_order_line's base-unit quantities. Always positive
    -- — unlike goods_receipt_line (which stores a reversal as a negated quantity fed straight into
    -- PostMovementCommand), a delivery's reversal is a separate, explicit MovementType.RECEIPT call
    -- with this same positive magnitude, not a sign flip on the stored row — there is no shared
    -- code path here to keep a sign convention consistent across.
    quantity            numeric(19, 6) NOT NULL,
    -- The moving-weighted-average cost the stock ledger itself returned for this issue — never a
    -- caller input (unlike a purchase's unit_cost, which the supplier negotiates). This is what
    -- drives the Dr COGS / Cr Inventory posting; it has nothing to do with unit_price below.
    unit_cost           numeric(19, 4) NOT NULL,

    CONSTRAINT delivery_line_quantity_positive CHECK (quantity > 0),
    CONSTRAINT delivery_line_unit_cost_not_negative CHECK (unit_cost >= 0),
    -- Closes the single-request bypass: one delivery with two lines against the same order line and
    -- batch, each individually under the remaining quantity, together over it.
    CONSTRAINT delivery_line_once_per_batch UNIQUE (delivery_id, sales_order_line_id, batch_id),
    -- Both halves of the composite FK that makes a cross-order reference structurally impossible.
    CONSTRAINT delivery_line_delivery_order_fk
        FOREIGN KEY (delivery_id, sales_order_id) REFERENCES sales.delivery (id, sales_order_id),
    CONSTRAINT delivery_line_sol_order_fk
        FOREIGN KEY (sales_order_line_id, sales_order_id)
        REFERENCES sales.sales_order_line (id, sales_order_id)
);

-- No separate (delivery_id) index: the line's composite unique constraint leads with it (DoD §5).
CREATE INDEX delivery_line_order_line_idx ON sales.delivery_line (sales_order_line_id);

CREATE TRIGGER delivery_line_append_only BEFORE UPDATE OR DELETE ON sales.delivery_line
    FOR EACH ROW EXECUTE FUNCTION platform.forbid_mutation();

-- ---------------------------------------------------------------- sales_invoice
--
-- Mirrors supplier_invoice exactly, VAT fields omitted entirely — deferred to v2/backlog
-- (docs/core/research/vat-tax-architecture.md). Net amount only, in V1.

CREATE TABLE sales.sales_invoice
(
    id              uuid PRIMARY KEY DEFAULT uuidv7(),
    organization_id uuid        NOT NULL,
    branch_id       uuid        NOT NULL,
    customer_id     uuid        NOT NULL,
    invoice_no      varchar(30) NOT NULL,
    occurred_at     timestamptz NOT NULL,
    memo            varchar(500),

    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      uuid,

    CONSTRAINT sales_invoice_no_unique UNIQUE (organization_id, invoice_no)
);

CREATE TRIGGER sales_invoice_append_only BEFORE UPDATE OR DELETE ON sales.sales_invoice
    FOR EACH ROW EXECUTE FUNCTION platform.forbid_mutation();

CREATE TABLE sales.sales_invoice_line
(
    id               uuid PRIMARY KEY DEFAULT uuidv7(),
    sales_invoice_id uuid           NOT NULL REFERENCES sales.sales_invoice (id),
    delivery_line_id uuid           NOT NULL REFERENCES sales.delivery_line (id),
    line_no          smallint       NOT NULL,
    quantity         numeric(19, 6) NOT NULL,
    unit_price       numeric(19, 4) NOT NULL,
    -- The amount this line bills, stored once and summed — never re-derived from quantity x
    -- unit_price, which for a line priced from its order's quote would re-introduce the rounding
    -- plan 15 removed.
    line_total       numeric(19, 4) NOT NULL,

    CONSTRAINT sales_invoice_line_unique UNIQUE (sales_invoice_id, line_no),
    CONSTRAINT sales_invoice_line_quantity_positive CHECK (quantity > 0),
    CONSTRAINT sales_invoice_line_unit_price_not_negative CHECK (unit_price >= 0),
    CONSTRAINT sales_invoice_line_total_not_negative CHECK (line_total >= 0)
);

-- No separate (sales_invoice_id) index: sales_invoice_line_unique leads with it (DoD §5).
-- Backs the INVOICE_EXCEEDS_DELIVERY running-total sum — supplier_invoice_line's own proven index.
CREATE INDEX sales_invoice_line_delivery_line_idx ON sales.sales_invoice_line (delivery_line_id);

CREATE TRIGGER sales_invoice_line_append_only BEFORE UPDATE OR DELETE ON sales.sales_invoice_line
    FOR EACH ROW EXECUTE FUNCTION platform.forbid_mutation();

-- ---------------------------------------------------------------- customer_receipt
--
-- Mirrors supplier_payment exactly. No "which invoice" column — that link lives once, durably, in
-- accounting.payment_allocation (generalized this plan to carry customer_id alongside supplier_id),
-- resolved via the existing LedgerQuery.entriesForDocument bridge.

CREATE TABLE sales.customer_receipt
(
    id              uuid PRIMARY KEY DEFAULT uuidv7(),
    organization_id uuid           NOT NULL,
    branch_id       uuid           NOT NULL,
    customer_id     uuid           NOT NULL,
    receipt_no      varchar(30)    NOT NULL,
    amount          numeric(19, 4) NOT NULL,
    payment_method  varchar(20)    NOT NULL,
    reference       varchar(100),
    occurred_at     timestamptz    NOT NULL,
    memo            varchar(500),

    created_at      timestamptz    NOT NULL DEFAULT now(),
    created_by      uuid,

    CONSTRAINT customer_receipt_no_unique UNIQUE (organization_id, receipt_no),
    CONSTRAINT customer_receipt_amount_positive CHECK (amount > 0),
    CONSTRAINT customer_receipt_method_valid
        CHECK (payment_method IN ('CASH', 'BANK_TRANSFER', 'MOBILE_BANKING', 'CHEQUE'))
);

CREATE TRIGGER customer_receipt_append_only BEFORE UPDATE OR DELETE ON sales.customer_receipt
    FOR EACH ROW EXECUTE FUNCTION platform.forbid_mutation();

-- ---------------------------------------------------------------- recurring_order_template
--
-- Mutable master data, NOT a ledger — a saved prefill for a recurring customer (plan 14's own
-- "Why": "5kg every Monday," "half-kg every day"). Never posts to inventory or accounting by
-- itself, and nothing ever generates a sale from it automatically — no scheduler, no cron, no
-- workflow engine (CLAUDE.md's own "Do not" list). A human reads it back and feeds its fields into
-- a quick-sale (or staged order) call, each time, by hand.

CREATE TABLE sales.recurring_order_template
(
    id              uuid PRIMARY KEY     DEFAULT uuidv7(),
    organization_id uuid          NOT NULL,
    branch_id       uuid          NOT NULL,
    warehouse_id    uuid          NOT NULL,
    customer_id     uuid          NOT NULL,
    product_id      uuid          NOT NULL,
    uom_id          uuid          NOT NULL,
    quantity        numeric(19, 6) NOT NULL,
    unit_price      numeric(19, 4),
    frequency       varchar(20)   NOT NULL,
    -- ISO-8601 day-of-week (1 = Monday .. 7 = Sunday), only meaningful when frequency = 'WEEKLY'.
    day_of_week     smallint,
    status          varchar(20)   NOT NULL DEFAULT 'ACTIVE',
    memo            varchar(500),

    created_at      timestamptz   NOT NULL DEFAULT now(),
    created_by      uuid,
    updated_at      timestamptz   NOT NULL DEFAULT now(),
    updated_by      uuid,
    version         bigint        NOT NULL DEFAULT 0,

    CONSTRAINT recurring_order_template_quantity_positive CHECK (quantity > 0),
    CONSTRAINT recurring_order_template_price_not_negative CHECK (unit_price IS NULL OR unit_price >= 0),
    CONSTRAINT recurring_order_template_frequency_valid CHECK (frequency IN ('DAILY', 'WEEKLY')),
    CONSTRAINT recurring_order_template_day_of_week_valid
        CHECK (day_of_week IS NULL OR day_of_week BETWEEN 1 AND 7),
    CONSTRAINT recurring_order_template_day_of_week_requires_weekly
        CHECK (frequency = 'WEEKLY' OR day_of_week IS NULL),
    CONSTRAINT recurring_order_template_status_valid CHECK (status IN ('ACTIVE', 'PAUSED', 'ARCHIVED'))
);

CREATE INDEX recurring_order_template_customer_idx ON sales.recurring_order_template (customer_id);

-- ---------------------------------------------------------------- customer_price (plan 16)
--
-- A customer's own selling price for one product in one unit, from a moment on. Insert-only
-- history: a price change is a new row with a later effective_from, so a price in force yesterday
-- is still answerable today, and nothing already priced (order lines keep the price they were
-- created with) can ever be re-priced by an edit here. A mistake is corrected by a newer row.

CREATE TABLE sales.customer_price
(
    id              uuid PRIMARY KEY DEFAULT uuidv7(),
    organization_id uuid           NOT NULL,
    customer_id     uuid           NOT NULL,
    product_id      uuid           NOT NULL,
    uom_id          uuid           NOT NULL,
    unit_price      numeric(19, 4) NOT NULL,
    effective_from  timestamptz    NOT NULL,

    created_at      timestamptz    NOT NULL DEFAULT now(),
    created_by      uuid,

    CONSTRAINT customer_price_unit_price_not_negative CHECK (unit_price >= 0),
    -- Also the lookup index: "newest row for (customer, product, unit) not after t".
    CONSTRAINT customer_price_once_per_moment
        UNIQUE (customer_id, product_id, uom_id, effective_from)
);

CREATE TRIGGER customer_price_append_only BEFORE UPDATE OR DELETE ON sales.customer_price
    FOR EACH ROW EXECUTE FUNCTION platform.forbid_mutation();
