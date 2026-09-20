# Plan 12 — purchasing (PO → GRN → supplier invoice → payment, plus direct purchase)

Status: **implemented, 2026-09-20/21** — approved, built, and independently audited twice
(`module-auditor` and `definition-of-done-auditor`, run separately, converging on the same four
real defects). All four fixed and regression-tested; see "Implementation notes" below for the
deviations found while building, and "Open questions" for what's left, all genuinely external
(Bangladesh tax law, real business rhythm) rather than implementation gaps.

Before that: drafted 2026-09-19, revised 2026-09-20 after a three-agent design review
(`business-rules-auditor`, `business-scenario-simulator`, `database-design-auditor`) run against
the first draft, before any code existed — the same discipline plan 11 used. All three executed or
empirically verified their findings against the real, shipped `inventory`/`accounting`/`supplier`
modules and a throwaway Postgres 18 instance. **34+ real defects found across the three reports,
several proven independently by two or three agents through different methods (live concurrency
races on real Postgres, worked double-entry arithmetic, direct schema application). All fixed
below; a handful of genuine Bangladesh-tax-law and business-rhythm questions are recorded as open
questions rather than guessed at.** See "Design review" at the end for the full findings-to-fix map.

## Why, and what's already decided

Phase 4. Spec §10.1: PO → GRN → invoice → payment, with GRNI bridging the gap between receiving
goods and receiving the bill. Plans 09/10/11's own discipline again: build what this phase's real
caller needs, defer the rest with a stated reason.

**A second, structurally separate flow — `DirectPurchase` — is now in scope, alongside the formal
PO flow, because the first draft's single pipeline cannot represent this business's single most
common transaction.** The design review's business-rules-auditor and business-scenario-simulator
both independently reached the identical wall from different directions: a dairy distributor
collects raw milk once or twice daily from many small, often unregistered, farmers — no order is
placed, price is only known after a fat/SNF test at the gate, and payment is typically on the spot,
in cash or mobile banking, with no separate invoice document ever changing hands. Forcing this
through `PurchaseOrder → GoodsReceipt → SupplierInvoice → SupplierPayment` was proven live to
produce one of two bad outcomes: skip the invoice and `GRNI`/AP sit permanently wrong (measured:
a `-12,500.00` phantom AP balance and a `-12,500.00` GRNI residual that never clears), or fabricate
an invoice number for a document that doesn't exist, for every farmer, every day, forever — which
also collides with `supplier_invoice_no`'s uniqueness the moment the same fabricated format is
reused. Real dairy-ERP practice (confirmed by external research into how this software category
actually works) is that milk collection computes payment at the point of collection, in one act —
which is precisely what "goods received and fully settled in the same transaction, no GRNI
involved" means for the ledger. `DirectPurchase` is that one act: `Dr Inventory / Cr Cash-or-Bank`,
no PO, no GRNI, no AP, posted once. Formal procurement of packaged/manufactured goods (ghee,
packaging material) from an established vendor keeps the full PO/GRN/Invoice/Payment pipeline,
which genuinely fits that case, proven live in the same review.

**Only `PurchaseOrder` has a draft/approval lifecycle; `GoodsReceipt`, `SupplierInvoice`,
`SupplierPayment` and `DirectPurchase` are each created-and-posted in one transaction.** Unchanged
from the first draft's reasoning — confirmed correct by the review ("the single-transaction shape
genuinely holds... that is the plan's central claim and it survives", proven live against a
cancelled PO and against a closed fiscal period, both with zero leakage).

**Approval stays a single fixed gate, not a configurable chain** — unchanged; confirmed correct.

**Over-receipt tolerance stays zero — but it is now enforced correctly, and only in the aggregate,
never as a database `CHECK` on a mutable cache.** The first draft's zero-tolerance rule was proven
*completely defeated* by an unlocked read-modify-write race (two concurrent receipts for the same
remaining 40 kg both succeeded; the PO ended up 140 kg received against a 100 kg order, silently,
with the trial balance still netting to zero throughout) — the identical class of lesson plan 11's
review already taught about `stock_balance_reserved_not_exceeding_on_hand`, not carried forward
here. Fixed by locking, not by a stronger constraint: see "Aggregates and invariants."

**Two published-contract additions from the first draft are confirmed necessary, and a third is now
added — but the review found the two-decimal cost problem hiding directly underneath them:**

- **`inventory.api.command.BatchCommand`** — confirmed necessary (plan 09's own named gap). The
  review found it under-specified three ways, all fixed below: it must be idempotent under
  concurrency via `INSERT ... ON CONFLICT DO NOTHING` (the exact pattern
  `StockBalanceRepository.insertIfAbsent` already uses — a naive read-then-insert was proven live to
  lose an entire GRN transaction to a `DuplicateKeyException` on the second of two concurrent
  callers); it must refuse rather than silently discard a second call naming the same `(productId,
  batchNo)` with a *different* `expiresOn`/`manufacturedOn` (proven live: the mismatch vanished
  silently); and it must derive `expiresOn` from `manufacturedOn + product.shelfLifeDays` when the
  caller doesn't supply one, because `catalog`'s own `product_shelf_life_required_if_tracked`
  `CHECK` already guarantees every batch-tracked product declares a shelf life — leaving it
  undeduced means a ghee batch with no `expiresOn` sorts last in plan 11's FEFO, the opposite of
  what a cold-store manager wants. It does **not** check authorization (same contract as
  `StockLedger.post`) — stated explicitly this time, because the review found the obvious
  implementation (delegating to `BatchService.create`, which requires `INVENTORY.ADJUST`) would 403
  a receiving clerk who correctly holds only `PURCHASING.RECEIVE`.
- **`catalog.api.query.UomConverter`, a conversion method — but it converts a quantity *and its
  unit cost together*, never quantity alone.** This is the review's one **CRITICAL**, found
  independently by two agents with matching worked arithmetic: converting only the quantity (5
  cases → 60 kg) while leaving `unit_cost` in the case-priced figure inflates inventory and every
  downstream COGS by the conversion factor — proven live at both 12× and, separately, exactly
  8.98× the true value — with the trial balance still balancing throughout, because both sides of
  the entry carry the identical wrong number. `UomConverter.convert(productId, quantity, fromUomId)`
  now returns a single `ConvertedLine(quantity, unitCost)` record so the two can never diverge by
  construction, not by caller discipline.
- **`catalog.api.query.ProductQuery`, a `shelfLifeDaysOf` method** — new, needed by `BatchCommand`'s
  derivation above; `catalog` already stores the value, nothing outside the module could read it.

**A supplier invoice line's cost must equal its `GoodsReceipt` line's own cost, or the invoice is
refused — `GRNI` provably nets to zero for a matched pair, always.** The first draft's own wording
was internally contradictory (its "In scope" section named cost, its invariant table and error
details were quantity-only) and, read either way, was proven to leave `GRNI` with a permanent
non-zero residual the moment a supplier's bill differs even slightly from what was recorded at
receipt — a real, not edge-case, scenario (milk's fat-test price, or any ordinary price revision).
A genuine price correction — spoken to the supplier and now agreed — is entered as a new,
zero-quantity GRN correction (see the append-only fix below) before the invoice, or via
`accounting`'s existing manual-entry endpoint; it is never smuggled into the invoice line itself.

**VAT-inclusive supplier pricing is now unambiguous, and folded into the cost-match rule above
rather than needing separate un-grossing arithmetic:** every `unit_cost` this module stores or
compares — on a PO line, a GRN line, an invoice line — **is net of VAT, always.** Because the
invoice's own net cost must equal the GRN's net cost (the rule directly above), there is no
separate "gross" figure this module ever computes from; VAT is simply `netAmount × tax_rate`,
where `tax_rate` and `price_inclusive` are snapshotted onto the invoice line at document date
(spec §9.7's own explicit requirement, which the first draft violated by storing only a
`tax_code_id` against `catalog.tax_code`'s live, mutable rate).

**Input VAT is only claimed when the supplier is VAT-registered.** Non-recoverable input tax must
be capitalised into the cost of the goods, not sit in a VAT-input asset account claiming a rebate
that doesn't exist — universal double-entry practice, not a jurisdiction-specific call. Gated on
`SupplierView.bin` being present (already published, collected by plan 06 for exactly this kind of
later use, and entirely unread by the first draft): if absent, the whole net amount capitalises
into `GRNI`/`Inventory` and no `VAT_INPUT` line is posted. The deeper Bangladesh-specific questions
— whether raw milk is exempt/zero-rated/standard, whether a Mushak 6.3 plus banking-channel payment
is required for the rebate, whether this business is a VDS/AIT withholding entity — are **not**
resolved here; they are spec's own Q-1, restated as concrete questions in "Open questions" for an
accountant or current NBR guidance, exactly as the review insisted rather than asserting an answer.

**Payment method records what actually happened; the ledger account it resolves to is a separate,
narrower decision.** The first draft's `CHECK (payment_method IN ('BANK','CASH'))` was proven not to
match — contrary to its own stated intent — the vocabulary `supplier` already ships
(`CASH, BANK_TRANSFER, MOBILE_BANKING, CHEQUE`, with a dedicated mobile-banking provider and number
specifically because bKash/Nagad is how individual farmers are actually paid, per `V7`'s own
comment). `supplier_payment.payment_method` now uses that exact four-value vocabulary; the service
resolves `BANK_TRANSFER`/`MOBILE_BANKING`/`CHEQUE` to the existing `BANK` account role and `CASH` to
`CASH` — a stated simplification (one pooled ledger account for every non-cash channel in V1, not a
new `AccountRole` per channel), not a silent mismatch. `DirectPurchase` uses the identical
vocabulary and resolution.

**Cross-document integrity is now a database fact, not only a service check** — the review proved
live, independently, that a `GoodsReceipt` line could name a `PurchaseOrder` line belonging to a
*different* PO (and a different supplier), and that a single `GoodsReceipt` could split one PO
line's over-receipt check across two lines each individually under the limit, bypassing it
entirely with no concurrency needed at all. Both closed with composite-key foreign keys and a
per-line uniqueness constraint — see the schema.

**A mis-keyed `GoodsReceipt` now has a real correction path.** The first draft's stated mechanism
(a manual reversing journal entry, plus an `ADJUSTMENT_OUT`) fixes the ledger and the stock but
never gives back the `purchase_order_line.received_quantity` capacity it consumed — proven to
permanently strand the remaining, never-arrived quantity with no way to re-receive it, for a
business keying dozens of receipts by hand daily where mis-keys are routine, not exceptional.
`GoodsReceipt` gains `reversalOfId`, the identical shape `journal_entry` already has, so a
correction is a real, append-only, one-reversal-per-GRN document — never an edit.

## In scope

- `purchasing.purchase_order` + `purchase_order_line`: `PurchaseOrder` — `create` (`DRAFT`),
  `approve`, `cancel`, `recordReceipt` (called once per `GoodsReceipt`, inside its transaction, PO
  row locked first — see invariants).
- `purchasing.goods_receipt` + `goods_receipt_line`: `GoodsReceipt.receive(...)` and
  `GoodsReceipt.reverse(...)` — the formal-vendor flow, unchanged in shape from the first draft,
  fixed in every mechanism named above.
- `purchasing.supplier_invoice` + `supplier_invoice_line`: `SupplierInvoice.record(...)` — cost
  matched to its GRN line, VAT computed net-of-VAT with a snapshotted rate, gated on supplier BIN.
- `purchasing.supplier_payment`: `SupplierPayment.record(...)` — real payment-method vocabulary.
- **New:** `purchasing.direct_purchase` + `direct_purchase_line`: `DirectPurchase.record(...)` —
  the informal/cash flow. One call, one transaction: `StockLedger.post(RECEIPT)` per line (batch
  creation via `BatchCommand` exactly as `GoodsReceipt` uses it, including day-lot derivation when
  no `batchNo` is given — see below), then one `PostingService.post` — `Dr Inventory / Cr
  Cash-or-Bank`, no `GRNI`, no `AP_CONTROL`, no VAT (see "Why" — this flow's target supplier
  population is the case where input VAT is not claimable in the first place; posting none is the
  mechanically correct default, not a shortcut).
- A batch-tracked product's line with no explicit `batchNo` (on either `GoodsReceipt` or
  `DirectPurchase`) derives one from the document's `occurredAt`, in the organization's timezone —
  `"AUTO-" + isoDate` — rather than refusing. A caller that wants a real, traceable lot number still
  supplies one; this is the floor for the case where nobody will type one every morning.
- `inventory.api.command.BatchCommand.createIfAbsent`, `catalog.api.query.UomConverter.convert`
  (returning `ConvertedLine`), `catalog.api.query.ProductQuery.shelfLifeDaysOf` — the three
  cross-module additions named above.
- Idempotency-Key on every state-changing endpoint, including `DirectPurchase`.
- Internal, non-gapless reference numbers via `SequenceService` on `GoodsReceipt`, `SupplierInvoice`
  (in addition to the supplier's own reference), `SupplierPayment` and `DirectPurchase` — a human
  needs something to write on the challan and quote on the phone; only `PurchaseOrder`'s number is
  gapless (see "Why" in the first draft — unchanged).
- A named refusal (`REQUIRED_ACCOUNT_NOT_CONFIGURED`) when any posting-time `LedgerQuery.accountFor`
  lookup (`INVENTORY`, `GRNI`, `AP_CONTROL`, `VAT_INPUT`, `BANK`, `CASH`) comes back empty, rather
  than an unhandled `NoSuchElementException` — this module cannot post a single document until a
  chart of accounts maps all six roles, which nothing before this plan has ever required to exist.
- Tests 4, 5, 6 instances for this module, including the specific races the review proved.

## Out of scope

- **Configurable multi-step approval chains, purchase requisitions** — unchanged.
- **A configurable over-receipt tolerance value** — unchanged; still zero, still an open question
  for the real shape.
- **`accounting.payment_allocation`'s write side** — unchanged in the decision, but the review
  sharpened *why* it matters sooner than "reporting nicety" suggested: `SupplierExposureQuery.
  outstandingPayable` can legitimately read negative (an advance) with no way to distinguish that
  from "we forgot to record an invoice" — both are real, both look identical. Recorded as a
  stronger open question, not reopened as in-scope.
- **`PurchaseOrderQuery` / any published `purchasing.api`** — the first draft published one with no
  real caller (`sales` doesn't exist, the module map draws no edge into `purchasing`). Guide's own
  rule against building an abstraction before a second implementation exists applies directly;
  dropped from this slice, added the day a real caller needs it.
- **A purchase-price-variance account, or any three-way price-match beyond the hard cost-match
  rule** — the cost-match rule *is* this plan's three-way match; a genuine renegotiated price is a
  new document (a GRN correction, or a fresh PO), never a variance absorbed silently.
- **Per-payment-channel GL accounts** (a distinct ledger account per mobile wallet/bank account) —
  `BANK`/`CASH` stay the only two roles; a stated simplification, not an oversight.
- **Cheque clearing (an unpresented-cheques account)** — a cheque posts straight to `BANK` on
  record, same as a transfer; if the business needs clearing-in-transit accounting, that's a
  follow-up, named here rather than silently assumed correct.
- **Purchase returns / debit notes, landed cost, multi-currency** — unchanged.
- **VAT on `DirectPurchase`** — see "Why."

## Schema — `V13__purchasing.sql`

(`V12` stays reserved for the deferred `V12__seed_accounting.sql`.)

```sql
CREATE SCHEMA IF NOT EXISTS purchasing;  -- declared in V1 — the first draft's bare CREATE SCHEMA
                                          -- failed a clean migration run on its first statement.

-- ---------------------------------------------------------------- purchase_order

CREATE TABLE purchasing.purchase_order
(
    id              uuid PRIMARY KEY     DEFAULT uuidv7(),
    organization_id uuid          NOT NULL,
    branch_id       uuid          NOT NULL,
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
    -- currency_code dropped from the first draft: multi-currency is out of scope project-wide, and
    -- a column with no CHECK against the organization's own currency was accepted-and-ignored, not
    -- enforced. Reintroduce properly, with a real comparison, if multi-currency is ever in scope.
);

-- Both leading on (organization_id, ...) with a trailing sort column — the first draft's single
-- (organization_id, status) index seq-scanned the dominant real-world case (93% of rows RECEIVED,
-- measured at realistic volume) because neither column is selective and neither carries the sort
-- the list endpoint needs. Two indexes, not one, exactly as plan 11 learned for the identical
-- optional-filter shape: measured 665 buffers / 10.1 ms -> 53 buffers / 0.09 ms with these in place,
-- flat in table size either way.
CREATE INDEX purchase_order_org_occurred_idx
    ON purchasing.purchase_order (organization_id, occurred_at DESC, id DESC);
CREATE INDEX purchase_order_org_status_occurred_idx
    ON purchasing.purchase_order (organization_id, status, occurred_at DESC, id DESC);

-- purchase_order_supplier_idx dropped from the first draft — measured zero index scans against
-- every query this plan's own API surface issues (no list-by-supplier endpoint exists). Add it back
-- in the same slice that adds that endpoint, per supplier's own stated precedent for this exact
-- situation (V7__supplier.sql: "an index earns its place once a real query exists to justify it").

CREATE TABLE purchasing.purchase_order_line
(
    id                 uuid PRIMARY KEY      DEFAULT uuidv7(),
    purchase_order_id  uuid           NOT NULL REFERENCES purchasing.purchase_order (id),
    line_no            smallint       NOT NULL,
    product_id         uuid           NOT NULL,
    uom_id             uuid           NOT NULL,
    -- Stored in the product's BASE unit, always — uom_id is the unit the order was PLACED in, kept
    -- for display/the printed PO only. Converting at creation (via UomConverter.convert) means
    -- ordered_quantity and received_quantity are never compared across two different units, which
    -- is exactly the spurious-OVER_RECEIPT bug the review proved live when a case-denominated order
    -- was compared against its post-conversion, base-unit receipt.
    ordered_quantity   numeric(19, 6) NOT NULL,
    received_quantity  numeric(19, 6) NOT NULL DEFAULT 0,
    unit_cost          numeric(19, 4) NOT NULL,
    tax_code_id        uuid,

    created_at         timestamptz    NOT NULL DEFAULT now(),
    updated_at         timestamptz    NOT NULL DEFAULT now(),
    version            bigint         NOT NULL DEFAULT 0,

    CONSTRAINT purchase_order_line_unique UNIQUE (purchase_order_id, line_no),
    -- The (id, purchase_order_id) pair is what makes a cross-PO goods_receipt_line reference
    -- structurally impossible (see goods_receipt_line below) — proven live without it: the database
    -- accepted a GRN line naming a PO line from a different, unrelated purchase order.
    CONSTRAINT purchase_order_line_id_po_unique UNIQUE (id, purchase_order_id),
    CONSTRAINT purchase_order_line_ordered_positive CHECK (ordered_quantity > 0),
    CONSTRAINT purchase_order_line_received_not_negative CHECK (received_quantity >= 0),
    -- Deliberately NOT also `received_quantity <= ordered_quantity` as a CHECK, unlike the first
    -- draft — proven live to be worthless as a concurrency guard (two concurrent receipts each read
    -- 60, each wrote 60+40=100, and 140 physical units landed while this CHECK never saw a value
    -- above 100) and, once the PO-row lock below makes the aggregate check the real guard, actively
    -- wrong: a GoodsReceipt.reverse() must be able to lower received_quantity, and there is no
    -- version of this CHECK that helps rather than fights that. Same lesson plan 11 already learned
    -- for stock_balance_reserved_not_exceeding_on_hand — enforced single-layer, in the aggregate,
    -- under the lock named below.
    CONSTRAINT purchase_order_line_unit_cost_not_negative CHECK (unit_cost >= 0)
);

CREATE INDEX purchase_order_line_po_idx ON purchasing.purchase_order_line (purchase_order_id);

-- ---------------------------------------------------------------- goods_receipt
--
-- Append-only, journal_entry's shape — with a correction path journal_entry already has and the
-- first draft didn't give this table: a mis-keyed receipt is fixed by a reversing GoodsReceipt,
-- never an edit, so the PO's received_quantity capacity is genuinely given back rather than
-- permanently stranded (proven live: without this, the remaining un-arrived quantity on a
-- mis-keyed PO line could never be received at all).

CREATE TABLE purchasing.goods_receipt
(
    id                uuid PRIMARY KEY DEFAULT uuidv7(),
    organization_id   uuid        NOT NULL,
    branch_id         uuid        NOT NULL,
    warehouse_id      uuid        NOT NULL,
    -- supplier_id is NOT accepted from the caller — derived from purchase_order.supplier_id by the
    -- service and stored here only for read convenience. The first draft accepted it independently,
    -- which the review found meant a GRN header could legally disagree with its own PO about which
    -- supplier the goods came from.
    supplier_id       uuid        NOT NULL,
    purchase_order_id uuid        NOT NULL REFERENCES purchasing.purchase_order (id),
    grn_no            varchar(30) NOT NULL,
    reversal_of_id    uuid        REFERENCES purchasing.goods_receipt (id),
    occurred_at       timestamptz NOT NULL,
    memo              varchar(500),

    created_at        timestamptz NOT NULL DEFAULT now(),
    created_by        uuid,

    CONSTRAINT goods_receipt_no_unique UNIQUE (organization_id, grn_no),
    -- (id, purchase_order_id) is the other half of the cross-PO integrity fix — see
    -- goods_receipt_line.
    CONSTRAINT goods_receipt_id_po_unique UNIQUE (id, purchase_order_id)
);

CREATE INDEX goods_receipt_po_idx ON purchasing.goods_receipt (purchase_order_id);
-- goods_receipt_org_occurred_idx dropped — measured zero index scans; no date-range list endpoint
-- exists in this plan's surface. Add with that endpoint.

-- One reversal per GRN, ever — journal_entry_reversal_once_idx's exact shape (V10).
CREATE UNIQUE INDEX goods_receipt_reversal_once_idx
    ON purchasing.goods_receipt (reversal_of_id) WHERE reversal_of_id IS NOT NULL;

CREATE TRIGGER goods_receipt_append_only BEFORE UPDATE OR DELETE ON purchasing.goods_receipt
    FOR EACH ROW EXECUTE FUNCTION platform.forbid_mutation();

CREATE TABLE purchasing.goods_receipt_line
(
    id                     uuid PRIMARY KEY DEFAULT uuidv7(),
    goods_receipt_id       uuid           NOT NULL,
    -- Denormalized from the parent GRN, deliberately — it is what makes the composite FK below
    -- possible, the same technique purchase_order_line_id_po_unique exists to support.
    purchase_order_id      uuid           NOT NULL,
    purchase_order_line_id uuid           NOT NULL,
    line_no                smallint       NOT NULL,
    product_id             uuid           NOT NULL,
    uom_id                 uuid           NOT NULL,
    -- Never NULL — the nil-uuid sentinel, matching every other batch_id column in the codebase
    -- (stock_balance, stock_movement, stock_reservation). The first draft made this one nullable;
    -- proven live to break a batch_id join between this table and inventory.stock_movement for
    -- every untracked-product row, the exact bug V9's own comment on the sentinel was written to
    -- prevent, and it also defeats the per-line uniqueness constraint below (NULLs are distinct).
    batch_id               uuid           NOT NULL DEFAULT '00000000-0000-0000-0000-000000000000',
    -- Quantity and unit_cost are BOTH already in the product's base unit here — converted once, by
    -- the service, via UomConverter.convert's single ConvertedLine result. uom_id above is kept for
    -- display/challan-matching only (what the supplier's own paper says), never compared against
    -- purchase_order_line's base-unit quantities.
    quantity               numeric(19, 6) NOT NULL,
    unit_cost              numeric(19, 4) NOT NULL,

    CONSTRAINT goods_receipt_line_quantity_not_zero CHECK (quantity <> 0),
    CONSTRAINT goods_receipt_line_unit_cost_not_negative CHECK (unit_cost >= 0),
    -- Closes the single-request bypass the review proved live: one GRN with two lines against the
    -- same PO line and batch, each individually under the remaining quantity, summed to an
    -- over-receipt the per-line check never saw. A batch-tracked product legitimately splitting one
    -- PO line's quantity across two DIFFERENT batches in one GRN is unaffected (the batch_id differs).
    CONSTRAINT goods_receipt_line_once_per_batch
        UNIQUE (goods_receipt_id, purchase_order_line_id, batch_id),
    -- Both halves of the composite FK that makes a cross-PO reference structurally impossible —
    -- proven live without this: a goods_receipt_line naming a real purchase_order_line that belongs
    -- to a DIFFERENT purchase_order than the one this GRN is actually for.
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

CREATE TABLE purchasing.supplier_invoice
(
    id                  uuid PRIMARY KEY DEFAULT uuidv7(),
    organization_id     uuid        NOT NULL,
    branch_id           uuid        NOT NULL,
    supplier_id         uuid        NOT NULL,
    invoice_no          varchar(30) NOT NULL,  -- this business's own internal reference
    supplier_invoice_no varchar(50) NOT NULL,  -- the supplier's own reference — required: this
                                                -- table is now only reached by the formal-vendor
                                                -- flow, which always has a real paper invoice; the
                                                -- no-document case is DirectPurchase's job instead.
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

-- supplier_invoice_org_idx / supplier_invoice_supplier_idx dropped — measured zero index scans;
-- no list-by-organization or list-by-supplier endpoint exists in this plan's surface.

CREATE TRIGGER supplier_invoice_append_only BEFORE UPDATE OR DELETE ON purchasing.supplier_invoice
    FOR EACH ROW EXECUTE FUNCTION platform.forbid_mutation();

CREATE TABLE purchasing.supplier_invoice_line
(
    id                    uuid PRIMARY KEY DEFAULT uuidv7(),
    supplier_invoice_id   uuid           NOT NULL REFERENCES purchasing.supplier_invoice (id),
    goods_receipt_line_id uuid           NOT NULL REFERENCES purchasing.goods_receipt_line (id),
    line_no               smallint       NOT NULL,
    quantity              numeric(19, 6) NOT NULL,
    -- Must equal the referenced goods_receipt_line's own unit_cost — enforced in the aggregate, not
    -- here (a cross-row CHECK can't reach a sibling table). See "Why": this is what makes GRNI
    -- provably net to zero for a fully matched pair, proven live to otherwise leave a permanent
    -- residual the moment a supplier's bill price differs from the GRN's.
    unit_cost             numeric(19, 4) NOT NULL,
    -- Snapshotted at document date, per spec §9.7's own explicit requirement — the first draft
    -- stored only tax_code_id against catalog.tax_code's live, mutable rate, which the review
    -- proved makes a historical VAT position unreproducible the day a rate changes.
    tax_code_id           uuid,
    tax_rate              numeric(5, 2)  NOT NULL DEFAULT 0,
    price_inclusive        boolean        NOT NULL DEFAULT false,
    tax_amount            numeric(19, 4) NOT NULL DEFAULT 0,

    CONSTRAINT supplier_invoice_line_unique UNIQUE (supplier_invoice_id, line_no),
    CONSTRAINT supplier_invoice_line_quantity_positive CHECK (quantity > 0),
    CONSTRAINT supplier_invoice_line_unit_cost_not_negative CHECK (unit_cost >= 0),
    CONSTRAINT supplier_invoice_line_tax_not_negative CHECK (tax_amount >= 0)
);

CREATE INDEX supplier_invoice_line_invoice_idx ON purchasing.supplier_invoice_line (supplier_invoice_id);
-- supplier_invoice_line_grn_line_idx is the one index the review specifically verified earns its
-- place — it backs the INVOICE_EXCEEDS_RECEIPT running-total sum, measured 2 buffers / 0.036 ms at
-- 72,810 rows.
CREATE INDEX supplier_invoice_line_grn_line_idx
    ON purchasing.supplier_invoice_line (goods_receipt_line_id);

CREATE TRIGGER supplier_invoice_line_append_only BEFORE UPDATE OR DELETE ON purchasing.supplier_invoice_line
    FOR EACH ROW EXECUTE FUNCTION platform.forbid_mutation();

-- ---------------------------------------------------------------- supplier_payment

CREATE TABLE purchasing.supplier_payment
(
    id              uuid PRIMARY KEY DEFAULT uuidv7(),
    organization_id uuid           NOT NULL,
    branch_id       uuid           NOT NULL,
    supplier_id     uuid           NOT NULL,
    payment_no      varchar(30)    NOT NULL,
    amount          numeric(19, 4) NOT NULL,
    -- The real vocabulary supplier already ships (V7), not the first draft's BANK/CASH-only subset
    -- — proven live to be unable to record a bKash payment, the primary channel for exactly the
    -- supplier population (individual farmers) this business pays most often.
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

-- supplier_payment_org_idx / supplier_payment_supplier_idx dropped — same reasoning as the other
-- speculative indexes above.

CREATE TRIGGER supplier_payment_append_only BEFORE UPDATE OR DELETE ON purchasing.supplier_payment
    FOR EACH ROW EXECUTE FUNCTION platform.forbid_mutation();

-- ---------------------------------------------------------------- direct_purchase
--
-- New. The informal/cash flow — see "Why". Append-only, no draft state, same shape as the other
-- three document tables, deliberately structurally separate from purchase_order: there is no order
-- to receive against, and none should be invented to make one fit.

CREATE TABLE purchasing.direct_purchase
(
    id              uuid PRIMARY KEY DEFAULT uuidv7(),
    organization_id uuid        NOT NULL,
    branch_id       uuid        NOT NULL,
    warehouse_id    uuid        NOT NULL,
    supplier_id     uuid        NOT NULL,
    reference_no    varchar(30) NOT NULL,
    payment_method  varchar(20) NOT NULL,
    occurred_at     timestamptz NOT NULL,
    memo            varchar(500),

    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      uuid,

    CONSTRAINT direct_purchase_no_unique UNIQUE (organization_id, reference_no),
    CONSTRAINT direct_purchase_method_valid
        CHECK (payment_method IN ('CASH', 'BANK_TRANSFER', 'MOBILE_BANKING', 'CHEQUE'))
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
```

All cross-module ids remain plain `uuid`, no FK — verified in the review to be genuinely absent
throughout the first draft (the exact mistake plan 11's first draft made is not repeated here).
Within-module FKs are real, including the new composite pairs.

## Aggregates and invariants

| Aggregate | Invariants |
|---|---|
| `PurchaseOrder` | `≥1` line; `create` only builds `DRAFT`; `approve` only from `DRAFT`; `cancel` only from `DRAFT`/`APPROVED` and only while every line's `received_quantity` is zero; `close` (new — see below) only from `PARTIALLY_RECEIVED`. **`recordReceipt` and `cancel` both begin by locking the `purchase_order` row itself** (`SELECT ... FOR UPDATE`) — proven necessary live: without it, two concurrent receipts for the same remaining quantity both read the stale figure and both succeed (140 received against a 100-unit order, silently, with the trial balance still balancing), and a GRN naming two lines deadlocks against a second GRN naming the same two lines in the opposite order. Locking the single root row, once, per `GoodsReceipt`, removes the need for any per-line lock ordering at all — verified live to resolve both the lost-update and the deadlock. Inside that lock, `recordReceipt` sums **every** line of the *incoming* GRN by `purchase_order_line_id` first, then checks each sum against that line's remaining capacity once — not line-by-line — closing the single-request bypass proven live in the first draft (two lines in one GRN, each individually under the limit, together over it). |
| `Batch (close)` — `close` transition | New status, distinct from `CANCELLED`: goods were received, no more are expected, don't count the shortfall as still-open forever. Permitted only from `PARTIALLY_RECEIVED`. |
| `GoodsReceipt` | `≥1` line; every line's `quantity ≠ 0` (a reversal's lines are negative); `supplier_id`/`organization_id`/`branch_id` are read from the locked `PurchaseOrder`, never accepted from the caller; a batch-tracked product's line without a `batchNo` gets one derived from `occurredAt` in the org's timezone, via `BatchCommand.createIfAbsent`; `reverse(originalId, occurredAt)` posts the mirror lines (negated quantity, same cost), refused if the original is itself a reversal or already has one (the partial unique index), and gives back exactly the reversed quantity to `PurchaseOrder.recordReceipt` (which may lower `received_quantity` — the removed `CHECK` from the schema is what makes this possible at all). |
| `SupplierInvoice` | `≥1` line; every line's `goods_receipt_line_id` belongs to a GRN for `supplier_id`; **cross-aggregate, in the service, with a stated reason** (plan 10/11's own shape): before summing, the service locks the referenced `goods_receipt_line` row(s) (`SELECT ... FOR UPDATE`, sorted by id when an invoice touches more than one) — proven necessary live: without it, two concurrent invoices each billing the full quantity of the same GRN line both succeed, doubling the real liability with no constraint catching it, and every journal entry involved still balances. A line's `quantity` may not exceed its GRN line's own quantity minus prior invoice lines against it (`INVOICE_EXCEEDS_RECEIPT`); a line's `unit_cost` must equal its GRN line's own `unit_cost` exactly (`INVOICE_COST_MISMATCH` otherwise — see "Why"); VAT posts only if `SupplierView.bin` is present. |
| `SupplierPayment` | `amount > 0`; `supplier_id` active **and** in `organization_id` — the first draft's stated invariant used `existsAndActive(id)` alone, which the review found does not check organization at all; the service now also calls `SupplierQuery.organizationOf`. No cross-aggregate check against outstanding AP (confirmed correct: an advance is unusual, not invalid) — `SupplierExposureQuery.outstandingPayable` reading negative afterward is expected and is exactly the case `payment_allocation`'s deferred write side would disambiguate from "we forgot the invoice," named in "Open questions." |
| `DirectPurchase` | `≥1` line; same batch/UoM handling as `GoodsReceipt`; posts one balanced entry, `Dr Inventory / Cr Cash-or-Bank`, keyed off `payment_method`'s resolved account role — no `GRNI`, no `AP_CONTROL`, no VAT line, ever. |

**Every posting site (`GoodsReceipt.receive`, `.reverse`, `SupplierInvoice.record`, `SupplierPayment.
record`, `DirectPurchase.record`) resolves its accounts via `LedgerQuery.accountFor` and refuses with
`REQUIRED_ACCOUNT_NOT_CONFIGURED` if any role it needs isn't mapped**, rather than an unhandled empty
`Optional` — proven necessary: nothing before this plan required `INVENTORY`/`GRNI`/`AP_CONTROL`/
`VAT_INPUT`/`BANK`/`CASH` to all exist, and this module cannot post a single document otherwise. A
seeded chart of accounts (the deferred `V12__seed_accounting.sql`, or an equivalent manual setup) is
now a stated prerequisite for this module being usable at all in a fresh environment — see "Open
questions."

## API surface

New additions to already-published contracts:

```java
// inventory.api.command
public interface BatchCommand {
    /** Idempotent on (productId, batchNo) via INSERT ... ON CONFLICT DO NOTHING (not read-then-
     *  insert — proven live to lose a whole caller transaction to a duplicate-key error otherwise).
     *  expiresOn, if null, is derived from manufacturedOn + ProductQuery.shelfLifeDaysOf(productId).
     *  A second call naming the same (productId, batchNo) with DIFFERENT manufacturedOn/expiresOn
     *  is refused (BATCH_ATTRIBUTES_MISMATCH), not silently ignored. No authorization check — same
     *  contract as StockLedger.post; the caller (purchasing) has already authorized its own action. */
    BatchView createIfAbsent(UUID productId, String batchNo, LocalDate manufacturedOn, LocalDate expiresOn);
}

// catalog.api.query.UomConverter — one new method, returning both figures together
public record ConvertedLine(BigDecimal quantity, BigDecimal unitCost) {}
ConvertedLine convert(UUID productId, BigDecimal quantity, BigDecimal unitCost, UUID fromUomId);

// catalog.api.query.ProductQuery — one new method
Optional<Integer> shelfLifeDaysOf(UUID productId);
```

No published `purchasing.api` in this slice — see "Out of scope."

HTTP (all under `/api/v1/purchasing`):

```
POST   /purchase-orders                          (DRAFT, Idempotency-Key)
GET    /purchase-orders?organizationId=&status=
GET    /purchase-orders/{id}
POST   /purchase-orders/{id}/approve             (Idempotency-Key)
POST   /purchase-orders/{id}/cancel              (Idempotency-Key)
POST   /purchase-orders/{id}/close               (Idempotency-Key)
POST   /goods-receipts                           (Idempotency-Key)
POST   /goods-receipts/{id}/reverse              (Idempotency-Key)
GET    /goods-receipts/{id}
POST   /supplier-invoices                        (Idempotency-Key)
GET    /supplier-invoices/{id}
POST   /supplier-payments                        (Idempotency-Key)
GET    /supplier-payments/{id}
POST   /direct-purchases                         (Idempotency-Key)
GET    /direct-purchases/{id}
```

`PurchasingPermission` (scope `ORGANIZATION` for the formal flow; `WAREHOUSE` for receiving — see
below):

- `READ` — every `GET`.
- `MANAGE` — create/cancel/close a `DRAFT`/`PARTIALLY_RECEIVED` PO. Scope `ORGANIZATION`.
- `APPROVE` — `DRAFT → APPROVED`. Scope `ORGANIZATION`. Separate from `MANAGE` deliberately —
  segregation of duties.
- `RECEIVE` — create/reverse a `GoodsReceipt`. **Scope `WAREHOUSE`, not `ORGANIZATION`** — the first
  draft inherited `accounting.ACCOUNTING.POST`'s organization-only precedent for a physical
  receiving action, which the review correctly called the wrong precedent to copy: a storekeeper
  receiving goods is not an accountant posting journal entries, and `inventory`'s own reservation
  read endpoint was deliberately tightened to require a warehouse scope for the identical reason
  (test 6's defect class). `GoodsReceipt.warehouseId` is validated against `organizationId` before
  anything is touched.
- `INVOICE` — create a `SupplierInvoice`. Scope `ORGANIZATION`.
- `PAY` — create a `SupplierPayment`. Scope `ORGANIZATION`. Separate from `INVOICE`.
- `DIRECT_PURCHASE` — create a `DirectPurchase`. Scope `WAREHOUSE`, same reasoning as `RECEIVE` — one
  permission for the compound receive-and-settle action, matching how a single trusted person (a
  milk-collection agent) actually holds it in this business. **No same-person check exists anywhere
  in this permission set, and none is planned** — a solo owner-operator holding every permission
  must keep working exactly as well as a staffed business splitting them; recorded here so a later
  slice does not "fix" this into a lockout.

`PurchasingError` (`PURCHASING.*`):

- `PURCHASE_ORDER_NOT_FOUND` (404), `SUPPLIER_INACTIVE` (409), `PURCHASE_ORDER_NOT_DRAFT` (409),
  `PURCHASE_ORDER_NOT_APPROVED` (409), `PURCHASE_ORDER_ALREADY_CANCELLED`/`_CLOSED` (409),
  `CANNOT_CANCEL_PARTIALLY_RECEIVED` (409), `OVER_RECEIPT` (409 — details carry
  `orderedQuantity`/`alreadyReceived`/`requested`, in the PO line's base unit), `PO_LINE_NOT_FOUND`
  (404), `GRN_LINE_NOT_FOUND` (404), `INVOICE_EXCEEDS_RECEIPT` (409 — details carry
  `receivedQuantity`/`alreadyBilled`/`requested`, corrected from the first draft's PO-shaped keys on
  a GRN-shaped check), `INVOICE_COST_MISMATCH` (409 — details carry `grnUnitCost`/`invoiceUnitCost`),
  `GOODS_RECEIPT_ALREADY_REVERSED` (409), `REQUIRED_ACCOUNT_NOT_CONFIGURED` (409 — details carry
  the missing `AccountRole`), `NO_CONVERSION_DEFINED` (422 — `UomConverter.convert` asked to convert
  between two units with no `uom_conversion` row and neither is the base unit),
  `BATCH_ATTRIBUTES_MISMATCH` (409, raised by `inventory` but reachable from here).

## Tests

- **Test 4 (concurrency), proven-live instances, not hypothetical ones:**
  - Two concurrent `GoodsReceipt`s each receiving the last remaining quantity on one PO line:
    exactly one succeeds, the loser gets `OVER_RECEIPT` with accurate details, `received_quantity`
    never exceeds `ordered_quantity` — the exact race the design review proved defeats the
    first draft's unlocked version.
  - A `GoodsReceipt` naming two PO lines, raced against a second `GoodsReceipt` naming the same two
    lines in the opposite order: both complete, no deadlock — the exact race proven live to 500 in
    the first draft.
  - Two concurrent `SupplierInvoice`s each billing the full quantity of one `GoodsReceipt` line:
    exactly one succeeds, the loser gets `INVOICE_EXCEEDS_RECEIPT`, the GRN line is never
    double-billed.
  - `cancel` racing `recordReceipt` on the same PO: whichever commits first wins cleanly; the loser
    never sees a `CANCELLED` PO with stock already received against it.
- **Test 5 (idempotency)** — a replayed key on every endpoint, `DirectPurchase` included, creates
  nothing twice.
- **Test 6 (isolation)** — organization-scoped for PO/invoice/payment, **warehouse-scoped** for
  `GoodsReceipt`/`DirectPurchase`; out-of-scope and nonexistent return the identical 404 code.
- A single GRN with two lines against the same PO line, each individually under the remaining
  quantity but together over it, is refused — the single-request bypass proven live in the first
  draft.
- A `GoodsReceipt` line naming a real `purchase_order_line_id` that belongs to a different PO is
  refused by the database even if a service check were bypassed — proven live to be accepted
  without the composite FK.
- A PO placed in `CASE`, received in the base unit: `stock_movement`/`stock_balance` carry the
  correct **converted cost**, not the case-priced figure — the module's one CRITICAL, with the
  worked numeric example from the review as the test's own assertion.
- `GRNI` nets to exactly `0.0000` after a fully matched receipt→invoice pair, including when the
  GRN was split into two partial receipts at different costs and the invoice bills them as two
  matching lines; an invoice line priced differently from its GRN line is refused with
  `INVOICE_COST_MISMATCH`, writing nothing.
- VAT is posted only when the supplier has a `bin`; an unregistered supplier's invoice capitalises
  the full net amount with no `VAT_INPUT` line.
- `GoodsReceipt.reverse` on a mis-keyed receipt: the ledger entry mirrors correctly, stock reverses
  via a negative movement, and `PurchaseOrder.received_quantity` drops back down, making the
  remaining quantity receivable again — the correction path the first draft didn't have.
- `BatchCommand.createIfAbsent` is idempotent under two concurrent callers naming the same
  `(productId, batchNo)` (one wins, one gets the same row back, neither loses the caller's
  transaction); a second call with mismatched `expiresOn` is refused, not silently dropped; a call
  with no `expiresOn` derives one from the product's `shelfLifeDays`.
- `DirectPurchase` posts exactly `Dr Inventory / Cr Cash-or-Bank`, no `GRNI`/`AP_CONTROL`/VAT line,
  and `SupplierExposureQuery.outstandingPayable` is unaffected by it (there is nothing to owe).
- Every new/changed published method (`BatchCommand.createIfAbsent`, `UomConverter.convert`,
  `ProductQuery.shelfLifeDaysOf`) gets a raw-SQL-seeded test.
- A GRN/invoice/payment/direct-purchase whose `occurredAt` lands in a closed fiscal period is
  refused with zero leakage (stock, PO state, everything rolls back) — proven correct behaviour in
  the review; one test per document type pins it.

## How the human verifies it by hand

```bash
curl -X POST .../purchase-orders -H "Idempotency-Key: $(uuidgen)" -d '{...}'
curl -X POST .../purchase-orders/$PO_ID/approve -H "Idempotency-Key: $(uuidgen)"
curl -X POST .../goods-receipts -H "Idempotency-Key: $(uuidgen)" -d '{"purchaseOrderId":"'$PO_ID'", "lines":[...]}'
curl -X POST .../direct-purchases -H "Idempotency-Key: $(uuidgen)" \
  -d '{"supplierId":"'$FARMER_ID'","warehouseId":"'$WH'","paymentMethod":"MOBILE_BANKING","lines":[{"productId":"'$MILK'","quantity":200,"unitCost":62.5}]}'
```
```sql
SELECT * FROM accounting.journal_line jl JOIN accounting.journal_entry je ON je.id = jl.journal_entry_id
WHERE je.source_doc_type IN ('GRN','DIRECT_PURCHASE') AND je.source_doc_id = '<id>';

-- GRNI should net to zero once every GRN has a matching, fully-billed invoice:
SELECT SUM(jl.credit - jl.debit) FROM accounting.journal_line jl
JOIN accounting.account a ON a.id = jl.account_id WHERE a.role = 'GRNI' AND a.organization_id = '<org>';
```

## Implementation notes

Deviations from this plan found while building, and while fixing what the two post-build audits
(`module-auditor`, `definition-of-done-auditor` — run separately, converging independently on the
same four defects) found. Recorded per rule 5: every departure raised before or as soon as found,
not silently absorbed.

**Four real defects, found and fixed:**

1. **A supplier invoice could bill one GRN line twice inside a single request.** `SupplierInvoice.record`
   validated each line against the database's running total, but two lines in the *same* request
   naming the same GRN line each saw the pre-request total — the identical bypass class
   `PurchaseOrder.recordReceipt` was already hardened against on the receiving side, not carried
   across to invoicing. Fixed by locking every referenced GRN line once, sorted by id (which also
   closed a live deadlock — two invoices naming the same two lines in opposite order — the sort the
   `GoodsReceiptLineRepository` javadoc already claimed but the code never did), and tracking what
   the current request has already claimed on top of the database total.
2. **A fully-invoiced goods receipt could still be reversed**, restoring PO capacity and issuing
   stock back out while leaving the invoice's own `Dr GRNI / Cr AP` entry standing — a permanent
   GRNI/AP residual for goods that no longer exist. `doReverse` now refuses if any line has been
   billed (`PURCHASING.GOODS_RECEIPT_ALREADY_INVOICED`).
3. **`DirectPurchaseService` validated cross-references before authorizing**, letting an
   authenticated caller with no grant on a target organization learn whether a given branch id was
   real there from which of two error codes came back — the exact ordering defect this plan already
   fixed in `GoodsReceiptService.doReceive`, missed on the direct-purchase path. Fixed by
   authorizing on the caller's own warehouse first.
4. **A price-inclusive tax code would have posted VAT on top of a gross amount** — `SupplierInvoice`
   snapshots `priceInclusive` but the tax arithmetic never branched on it. Rather than implement the
   inclusive-tax split now, a price-inclusive tax code is refused outright on a purchase invoice
   (`PURCHASING.PRICE_INCLUSIVE_TAX_NOT_SUPPORTED`) — silently mis-posting was judged worse than
   refusing.

**Also closed from the same two audits:** `docs/core/api/error-catalog.md` was missing every
`PURCHASING.*` code (the module shipped with `./mvnw verify` red); the `GET /purchase-orders` list
was unbounded and N+1 (now keyset-paginated on `(occurred_at, id)`, the same shape
`InventoryService.movements` already uses, and fetch-joins `lines` in a separate query rather than
combining a fetch join with `LIMIT` — a documented Hibernate pitfall); `GoodsReceipt.reverse` always
used `Instant.now()` instead of a caller-supplied business timestamp (rule 9) — `/reverse` now takes
`{"occurredAt": ...}`; ~13 dead repository/domain methods removed; a `cancel`-racing-`recordReceipt`
concurrency test, replay tests on the remaining 7 of 8 state-changing endpoints, an aggregate-level
`PurchasingRulesTest` (no database), and a `PurchasingDatabaseIT` proving all seven append-only
tables' triggers actually fire were all added — the plan's own test list named them; they were not
written until the audits pointed at the gap. A `purchasing.document.posted` counter (tagged by
document type) was added to all five write paths — the first `MeterRegistry` use anywhere in this
codebase; nothing else in the project has one yet.

**Smaller, deliberate departures from the plan text, not defects:**

- The module publishes `purchasing/api/type/` (`PurchaseOrderStatus`, `PaymentMethod`) despite the
  plan saying no published `purchasing.api` in this slice — needed as the type of a request/response
  field; harmless, nothing outside the module imports it yet.
- VAT-on-an-unregistered-supplier is a hard refusal (`VAT_REQUIRES_SUPPLIER_BIN`), not the plan's
  original silent capitalize-with-no-VAT-line. Judged safer: a silently dropped tax line is
  indistinguishable from a correctly-exempt one until someone reconciles it by hand.
- Day-lot batch numbers are prefixed `LOT-`, not the plan's `AUTO-`.
- `UomConverter.convert` takes an explicit `toUomId` rather than deriving the product's base unit
  internally — the plan's version could be pointed at the wrong unit by a caller; this one can't.
- The error surface grew from the plan's ~16 named codes to 30 — expected growth, not scope creep.

## Open questions

Genuinely external — an accountant's answer, or time observing how the business actually pays
suppliers — not implementation gaps. None block calling this module done.


1. **Over-receipt tolerance's real shape** — unchanged from the first draft.
2. **Whether `payment_allocation`'s write side is needed sooner than "later"** — sharpened by the
   review: a negative `outstandingPayable` is indistinguishable from "we forgot to record an
   invoice" without it. Still deferred; revisit sooner if that ambiguity causes a real problem.
3. **Bangladesh VAT/withholding, restated as concrete questions for an accountant or current NBR
   guidance (spec's own Q-1):** (a) is unprocessed liquid milk from unregistered farmers exempt,
   zero-rated, or standard-rated, and must it still enter a statutory purchase register even if
   exempt; (b) what rate applies to ghee/butter/paneer/cheese, and does retail packaging change it;
   (c) is the input-VAT rebate conditional on a Mushak 6.3 plus banking-channel payment above a
   threshold, and what is that threshold; (d) is this business a VDS withholding entity, and on
   which purchases must it deduct VAT at source (Mushak 6.6); (e) what AIT/TDS applies to supplier
   payments, at what rates, against which supplier categories. None of these are guessed at in this
   plan — the BIN-presence gate is the one universal-accounting piece that doesn't need an answer
   first.
4. **Whether a per-farmer running tab (buy today, settle weekly/fortnightly) is common enough to
   need its own shape**, versus `DirectPurchase` always meaning "settled now." The review's
   dairy-collection research describes same-day settlement as typical; if this business actually
   runs tabs, `DirectPurchase` may need an unsettled variant closer to the formal flow's AP step —
   raised here rather than guessed at, since building it wrong is a migration on append-only data
   later.
5. **Whether cheque payments need an unpresented-cheques clearing account** — named as deferred in
   "Out of scope"; revisit if the business actually pays suppliers by cheque with any regularity.
