CREATE SCHEMA IF NOT EXISTS purchasing;  -- declared in V1

-- Buying belongs to the organization, not to a location: only a purchase order is organization-wide.
-- The only place that matters is where goods LANDED — a location (a warehouse, or a store that
-- takes goods straight in) — and only the two documents that move stock name it: goods_receipt and
-- direct_purchase. The ledger entry they post is tagged with that location.

-- ---------------------------------------------------------------- purchase_order
--
-- Only PurchaseOrder has a draft/approval lifecycle in this module (spec §10.1's own diagram draws
-- exactly one DRAFT -> APPROVED note, over the PO). GoodsReceipt/SupplierInvoice/SupplierPayment/
-- DirectPurchase are each created-and-posted in one transaction, no draft state of their own.

CREATE TABLE purchasing.purchase_order
(
    id              uuid PRIMARY KEY     DEFAULT uuidv7(),
    organization_id uuid          NOT NULL,
    supplier_id     uuid          NOT NULL,
    po_no           varchar(30)   NOT NULL,
    status          varchar(20)   NOT NULL DEFAULT 'DRAFT',
    occurred_at     timestamptz   NOT NULL,
    memo            varchar(500),

    created_at      timestamptz   NOT NULL DEFAULT now(),
    created_by      uuid,
    updated_at      timestamptz   NOT NULL DEFAULT now(),
    updated_by      uuid,
    version         bigint        NOT NULL DEFAULT 0,

    CONSTRAINT purchase_order_no_unique UNIQUE (organization_id, po_no),
    CONSTRAINT purchase_order_status_valid CHECK (
        status IN ('DRAFT', 'APPROVED', 'PARTIALLY_RECEIVED', 'RECEIVED', 'CLOSED', 'CANCELLED')
    )
    -- No currency_code: multi-currency is out of scope project-wide, and a column with no CHECK
    -- against the organization's own currency would be accepted-and-ignored, not enforced.
);

-- Two indexes, not one leading on (organization_id, status) — measured at realistic volume (93% of
-- rows in the dominant RECEIVED status): a single (org, status) index seq-scans because neither
-- column is selective and neither carries the sort the list endpoint needs. Same fix plan 11's
-- design review already proved for stock_reservation's identical optional-filter shape.
CREATE INDEX purchase_order_org_status_occurred_idx
    ON purchasing.purchase_order (organization_id, status, occurred_at DESC, id DESC);

CREATE TABLE purchasing.purchase_order_line
(
    id                 uuid PRIMARY KEY      DEFAULT uuidv7(),
    purchase_order_id  uuid           NOT NULL REFERENCES purchasing.purchase_order (id),
    line_no            smallint       NOT NULL,
    product_id         uuid           NOT NULL,
    uom_id             uuid           NOT NULL,
    -- Stored in the product's BASE unit, always. uom_id is the unit the order was placed in, kept
    -- for display/the printed PO only — converted once, at creation, via UomConverter.convert, so
    -- ordered_quantity/received_quantity are never compared across two different units (the
    -- spurious OVER_RECEIPT bug a case-denominated order produced when compared against its
    -- post-conversion base-unit receipt).
    ordered_quantity   numeric(19, 6) NOT NULL,
    received_quantity  numeric(19, 6) NOT NULL DEFAULT 0,
    unit_cost          numeric(19, 4) NOT NULL,
    tax_code_id        uuid,

    created_at         timestamptz    NOT NULL DEFAULT now(),
    updated_at         timestamptz    NOT NULL DEFAULT now(),
    version            bigint         NOT NULL DEFAULT 0,

    CONSTRAINT purchase_order_line_unique UNIQUE (purchase_order_id, line_no),
    -- Makes a cross-PO goods_receipt_line reference structurally impossible — see
    -- goods_receipt_line's composite FKs below.
    CONSTRAINT purchase_order_line_id_po_unique UNIQUE (id, purchase_order_id),
    CONSTRAINT purchase_order_line_ordered_positive CHECK (ordered_quantity > 0),
    CONSTRAINT purchase_order_line_received_not_negative CHECK (received_quantity >= 0),
    -- Deliberately NOT also `received_quantity <= ordered_quantity` as a CHECK: proven worthless as
    -- a concurrency guard under an unlocked read-modify-write race (two concurrent receipts can
    -- each individually satisfy it while their sum exceeds it), and actively wrong once
    -- GoodsReceipt.reverse() needs to lower received_quantity. Enforced single-layer, in the
    -- aggregate, under the PurchaseOrder row lock (see PurchaseOrderService) — the identical lesson
    -- already learned for stock_balance_reserved_not_exceeding_on_hand.
    CONSTRAINT purchase_order_line_unit_cost_not_negative CHECK (unit_cost >= 0)
);

CREATE INDEX purchase_order_line_po_idx ON purchasing.purchase_order_line (purchase_order_id);

-- ---------------------------------------------------------------- goods_receipt
--
-- Append-only, journal_entry's shape, with the same correction path: a mis-keyed receipt is fixed
-- by a reversing GoodsReceipt (reversal_of_id), never an edit, so PurchaseOrder.received_quantity
-- capacity is genuinely given back rather than permanently stranded.

CREATE TABLE purchasing.goods_receipt
(
    id                uuid PRIMARY KEY DEFAULT uuidv7(),
    organization_id   uuid        NOT NULL,
    -- Where the goods were received: an organization.location id, a warehouse or a store taking goods
    -- straight in (core plans 23 and 25). The order does not name a place; each receipt does, so one order can be
    -- received in parts at different places.
    location_id       uuid        NOT NULL,
    -- The org unit that answered for location_id when this was recorded: stamped, never looked up
    -- (core plan 25, rule 19). Plain uuid, nullable - a location nobody runs has none.
    org_unit_id       uuid,
    -- Derived from purchase_order.supplier_id by the service, not accepted from the caller — a GRN
    -- header must not be able to disagree with its own PO about which supplier the goods came from.
    supplier_id       uuid        NOT NULL,
    purchase_order_id uuid        NOT NULL REFERENCES purchasing.purchase_order (id),
    grn_no            varchar(30) NOT NULL,
    reversal_of_id    uuid        REFERENCES purchasing.goods_receipt (id),
    occurred_at       timestamptz NOT NULL,
    memo              varchar(500),

    created_at        timestamptz NOT NULL DEFAULT now(),
    created_by        uuid,

    CONSTRAINT goods_receipt_no_unique UNIQUE (organization_id, grn_no),
    -- The other half of the cross-PO integrity fix — see goods_receipt_line.
    CONSTRAINT goods_receipt_id_po_unique UNIQUE (id, purchase_order_id)
);

CREATE INDEX goods_receipt_po_idx ON purchasing.goods_receipt (purchase_order_id);

-- One reversal per GRN, ever — journal_entry_reversal_once_idx's exact shape (V10).
CREATE UNIQUE INDEX goods_receipt_reversal_once_idx
    ON purchasing.goods_receipt (reversal_of_id) WHERE reversal_of_id IS NOT NULL;

CREATE TRIGGER goods_receipt_append_only BEFORE UPDATE OR DELETE ON purchasing.goods_receipt
    FOR EACH ROW EXECUTE FUNCTION platform.forbid_mutation();

CREATE TABLE purchasing.goods_receipt_line
(
    id                     uuid PRIMARY KEY DEFAULT uuidv7(),
    goods_receipt_id       uuid           NOT NULL,
    -- Denormalized from the parent GRN, deliberately — what makes the composite FK below possible.
    purchase_order_id      uuid           NOT NULL,
    purchase_order_line_id uuid           NOT NULL,
    line_no                smallint       NOT NULL,
    product_id             uuid           NOT NULL,
    uom_id                 uuid           NOT NULL,
    -- Never NULL — the nil-uuid sentinel, matching every other batch_id column in the codebase
    -- (stock_balance, stock_movement, stock_reservation). Keeps a batch_id join with
    -- inventory.stock_movement from silently dropping every untracked-product row.
    batch_id               uuid           NOT NULL DEFAULT '00000000-0000-0000-0000-000000000000',
    -- Both already in the product's base unit here — converted once, by the service, via
    -- UomConverter.convert's single ConvertedLine result. uom_id above is display/challan-matching
    -- only, never compared against purchase_order_line's base-unit quantities.
    quantity               numeric(19, 6) NOT NULL,
    unit_cost              numeric(19, 4) NOT NULL,

    CONSTRAINT goods_receipt_line_quantity_not_zero CHECK (quantity <> 0),
    CONSTRAINT goods_receipt_line_unit_cost_not_negative CHECK (unit_cost >= 0),
    -- Closes the single-request bypass: one GRN with two lines against the same PO line and batch,
    -- each individually under the remaining quantity, together over it. A batch-tracked product
    -- legitimately splitting one PO line's quantity across two DIFFERENT batches in one GRN is
    -- unaffected (batch_id differs).
    CONSTRAINT goods_receipt_line_once_per_batch
        UNIQUE (goods_receipt_id, purchase_order_line_id, batch_id),
    -- Both halves of the composite FK that makes a cross-PO reference structurally impossible.
    CONSTRAINT goods_receipt_line_grn_po_fk
        FOREIGN KEY (goods_receipt_id, purchase_order_id)
        REFERENCES purchasing.goods_receipt (id, purchase_order_id),
    CONSTRAINT goods_receipt_line_pol_po_fk
        FOREIGN KEY (purchase_order_line_id, purchase_order_id)
        REFERENCES purchasing.purchase_order_line (id, purchase_order_id)
);

CREATE INDEX goods_receipt_line_receipt_idx ON purchasing.goods_receipt_line (goods_receipt_id);
CREATE INDEX goods_receipt_line_po_line_idx ON purchasing.goods_receipt_line (purchase_order_line_id);

CREATE TRIGGER goods_receipt_line_append_only BEFORE UPDATE OR DELETE ON purchasing.goods_receipt_line
    FOR EACH ROW EXECUTE FUNCTION platform.forbid_mutation();

-- ---------------------------------------------------------------- supplier_invoice
--
-- Reached only by the formal-vendor flow, which always has a real paper invoice — the no-document
-- cash case is DirectPurchase's job instead, so supplier_invoice_no stays NOT NULL here.

CREATE TABLE purchasing.supplier_invoice
(
    id                  uuid PRIMARY KEY DEFAULT uuidv7(),
    organization_id     uuid        NOT NULL,
    supplier_id         uuid        NOT NULL,
    invoice_no          varchar(30) NOT NULL,  -- this business's own internal reference
    supplier_invoice_no varchar(50) NOT NULL,  -- the supplier's own reference
    invoice_date        date        NOT NULL,
    due_date            date        NOT NULL,
    occurred_at         timestamptz NOT NULL,
    memo                varchar(500),

    created_at          timestamptz NOT NULL DEFAULT now(),
    created_by          uuid,

    CONSTRAINT supplier_invoice_no_unique UNIQUE (organization_id, invoice_no),
    CONSTRAINT supplier_invoice_supplier_no_unique UNIQUE (supplier_id, supplier_invoice_no),
    CONSTRAINT supplier_invoice_dates_ordered CHECK (due_date >= invoice_date)
);

CREATE TRIGGER supplier_invoice_append_only BEFORE UPDATE OR DELETE ON purchasing.supplier_invoice
    FOR EACH ROW EXECUTE FUNCTION platform.forbid_mutation();

CREATE TABLE purchasing.supplier_invoice_line
(
    id                    uuid PRIMARY KEY DEFAULT uuidv7(),
    supplier_invoice_id   uuid           NOT NULL REFERENCES purchasing.supplier_invoice (id),
    goods_receipt_line_id uuid           NOT NULL REFERENCES purchasing.goods_receipt_line (id),
    line_no               smallint       NOT NULL,
    quantity              numeric(19, 6) NOT NULL,
    -- Must equal the referenced goods_receipt_line's own unit_cost — enforced in the aggregate
    -- (a cross-table CHECK can't reach a sibling row). This is what makes GRNI provably net to zero
    -- for a fully matched pair; a real price change is a new document, never smuggled in here.
    unit_cost             numeric(19, 4) NOT NULL,
    -- Snapshotted at document date, per spec §9.7 — never re-derived from catalog.tax_code's live,
    -- mutable rate.
    tax_code_id           uuid,
    tax_rate              numeric(5, 2)  NOT NULL DEFAULT 0,
    price_inclusive       boolean        NOT NULL DEFAULT false,
    tax_amount            numeric(19, 4) NOT NULL DEFAULT 0,

    CONSTRAINT supplier_invoice_line_unique UNIQUE (supplier_invoice_id, line_no),
    CONSTRAINT supplier_invoice_line_quantity_positive CHECK (quantity > 0),
    CONSTRAINT supplier_invoice_line_unit_cost_not_negative CHECK (unit_cost >= 0),
    CONSTRAINT supplier_invoice_line_tax_not_negative CHECK (tax_amount >= 0)
);

CREATE INDEX supplier_invoice_line_invoice_idx ON purchasing.supplier_invoice_line (supplier_invoice_id);
-- Backs the INVOICE_EXCEEDS_RECEIPT running-total sum — the one index proven, at volume, to matter.
CREATE INDEX supplier_invoice_line_grn_line_idx
    ON purchasing.supplier_invoice_line (goods_receipt_line_id);

CREATE TRIGGER supplier_invoice_line_append_only BEFORE UPDATE OR DELETE ON purchasing.supplier_invoice_line
    FOR EACH ROW EXECUTE FUNCTION platform.forbid_mutation();

-- ---------------------------------------------------------------- supplier_payment

CREATE TABLE purchasing.supplier_payment
(
    id              uuid PRIMARY KEY DEFAULT uuidv7(),
    organization_id uuid           NOT NULL,
    supplier_id     uuid           NOT NULL,
    payment_no      varchar(30)    NOT NULL,
    amount          numeric(19, 4) NOT NULL,
    -- supplier's own real vocabulary (V7), not a BANK/CASH-only subset — a mobile-banking payment
    -- (bKash/Nagad) is the primary channel for many individual suppliers in this market.
    payment_method  varchar(20)    NOT NULL,
    reference       varchar(100),
    occurred_at     timestamptz    NOT NULL,
    memo            varchar(500),

    created_at      timestamptz    NOT NULL DEFAULT now(),
    created_by      uuid,

    CONSTRAINT supplier_payment_no_unique UNIQUE (organization_id, payment_no),
    CONSTRAINT supplier_payment_amount_positive CHECK (amount > 0),
    CONSTRAINT supplier_payment_method_valid
        CHECK (payment_method IN ('CASH', 'BANK_TRANSFER', 'MOBILE_BANKING', 'CHEQUE'))
);

CREATE TRIGGER supplier_payment_append_only BEFORE UPDATE OR DELETE ON purchasing.supplier_payment
    FOR EACH ROW EXECUTE FUNCTION platform.forbid_mutation();

-- ---------------------------------------------------------------- direct_purchase
--
-- The informal flow: goods received from a supplier with no formal paperwork (typically an
-- unregistered individual farmer), no order, no GRNI, no VAT (exactly the population with no input
-- VAT to claim in the first place). Structurally separate from purchase_order on purpose: there is
-- no order to receive against, and none should be invented to make one fit.
--
-- Plan 13: a DirectPurchase never settles at creation — it always posts the full amount to
-- AP_CONTROL, tagged to the supplier, exactly like a SupplierInvoice does. Settlement is always a
-- separate, later SupplierPayment naming this document as what it pays (plan 13's "Why": every
-- purchase, formal or informal, becomes a payable invoice; a payment is always its own explicit
-- act). payment_method is therefore not this table's concern any more — it belongs to whichever
-- SupplierPayment eventually settles the debt.

CREATE TABLE purchasing.direct_purchase
(
    id              uuid PRIMARY KEY DEFAULT uuidv7(),
    organization_id uuid        NOT NULL,
    location_id     uuid        NOT NULL,   -- where the goods went: an organization.location id
    -- The org unit that answered for location_id when this was recorded: stamped, never looked up
    -- (core plan 25, rule 19). Plain uuid, nullable - a location nobody runs has none.
    org_unit_id     uuid,
    supplier_id     uuid        NOT NULL,
    reference_no    varchar(30) NOT NULL,
    occurred_at     timestamptz NOT NULL,
    memo            varchar(500),

    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      uuid,

    CONSTRAINT direct_purchase_no_unique UNIQUE (organization_id, reference_no)
);

CREATE TRIGGER direct_purchase_append_only BEFORE UPDATE OR DELETE ON purchasing.direct_purchase
    FOR EACH ROW EXECUTE FUNCTION platform.forbid_mutation();

CREATE TABLE purchasing.direct_purchase_line
(
    id                 uuid PRIMARY KEY DEFAULT uuidv7(),
    direct_purchase_id uuid           NOT NULL REFERENCES purchasing.direct_purchase (id),
    line_no            smallint       NOT NULL,
    product_id         uuid           NOT NULL,
    uom_id             uuid           NOT NULL,
    batch_id           uuid           NOT NULL DEFAULT '00000000-0000-0000-0000-000000000000',
    quantity           numeric(19, 6) NOT NULL,
    unit_cost          numeric(19, 4) NOT NULL,
    amount             numeric(19, 4) GENERATED ALWAYS AS (round(quantity * unit_cost, 4)) STORED,

    CONSTRAINT direct_purchase_line_unique UNIQUE (direct_purchase_id, line_no),
    CONSTRAINT direct_purchase_line_quantity_positive CHECK (quantity > 0),
    CONSTRAINT direct_purchase_line_unit_cost_not_negative CHECK (unit_cost >= 0)
);

CREATE INDEX direct_purchase_line_purchase_idx ON purchasing.direct_purchase_line (direct_purchase_id);

CREATE TRIGGER direct_purchase_line_append_only BEFORE UPDATE OR DELETE ON purchasing.direct_purchase_line
    FOR EACH ROW EXECUTE FUNCTION platform.forbid_mutation();
