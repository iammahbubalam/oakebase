# Plan 14 — `sales`: one universal order-to-cash system (staged order→deliver→invoice→receive, instant quick-sale, and recurring templates — same aggregates underneath all three)

Status: approved 2026-09-21, implementing in slices. Order of work follows guide §5: migration →
aggregate → unit tests → repository → service → controller → integration test, per document, in
dependency order (SalesOrder → generalized PaymentAllocationService → Delivery → SalesInvoice →
CustomerReceipt → statement → QuickSaleService → RecurringOrderTemplate).

## Context

Phase 5. The architecture spec (§10.2) designed `sales` as a staged chain — Sales Order → Delivery
→ Invoice → Receipt — mirroring `purchasing`'s PO → GRN → Invoice → Payment, with credit check and
stock reservation happening at SO-confirmation time.

First round with the human suggested cutting this down to "one instant sale document, nothing
staged" — that was **wrong, corrected directly by the human**: *"I don't want multiple system for
multiple types of deliver... I want universal system where I can do the order deliver invoice chain
or instant sale or... recurring [customer] like every Friday, every Monday, or every day."* The
real requirement is **one system, three ways of moving through it** — not three separate document
types bolted together, and not the staged chain thrown away.

**The resolution — how mature ERPs actually do this** (this is the standard pattern, not a
compromise): there is exactly **one commitment document** (`SalesOrder`) and its two downstream
documents (`Delivery`, `SalesInvoice`, then `CustomerReceipt`) — the *aggregates* are always the
same four. What differs between "instant" and "staged" is only **timing**: a staged sale calls each
step separately, over days; an instant sale calls all of them back-to-back inside one transaction,
through one convenience endpoint. Nothing about the data model changes based on which path a given
sale took — a fully-staged institutional order and a walk-in cash sale produce identical rows in
`sales_order`, `delivery`, `sales_invoice`, `customer_receipt`, and identical journal entries. This
is exactly what Odoo does (`sale.order` → `stock.picking` → `account.move`, auto-validated together
for a quick sale, created one at a time for a staged one) — confirmed during this session's own ERP
architecture research. It is also consistent with this project's own module map (`sales: SO →
delivery → invoice → receipt`) — the map was never wrong, it just needed a fast path through it.

**The four real needs, now unified into one design:**
1. **Staged flow** (a shop or institution orders today, gets delivered over the following days,
   billed later, pays later) — `SalesOrder` confirm → `Delivery` (repeatable, partial) → `SalesInvoice`
   (per-delivery or consolidated, mirrors `SupplierInvoice`'s own already-built multi-line-source
   matching) → `CustomerReceipt`.
2. **Instant/quick sale** (walk-in, or a route delivery you want done in one action) — one new
   endpoint, `POST /api/v1/sales-orders/quick-sale`, that runs create → confirm → deliver (full
   quantity) → invoice, in one transaction, through the *same* services the staged flow uses —
   optionally also recording a `CustomerReceipt` in the same call if `amountPaidNow` is given. Two
   documents (invoice, receipt) still exist and are still separately reportable even when created
   in the same instant — plan 13's own lesson (a document must never silently self-settle) is kept,
   not broken, by generating the receipt as its own explicit act inside the orchestration, never a
   flag on the invoice itself.
3. **Recurring customers** (e.g. "5kg every Monday," "half-kg every day") — a `RecurringOrderTemplate`
   that pre-fills the fields for a `quick-sale` (or a staged order) call. It never touches stock or
   the ledger on its own — no scheduler, no automatic generation (that would be a workflow engine,
   which `CLAUDE.md` forbids). Each day's actual delivery is still its own real `SalesOrder`
   (optionally tagged with which template it came from, for traceability only).
4. **VAT stays out** — confirmed separately and already recorded
   (`docs/core/research/vat-tax-architecture.md`, deferred to v2/backlog). Every posting below is
   net amount only; no tax code, no `VAT_OUTPUT` line, in V1.

**Demand forecasting** ("I may sell to 10 customers tomorrow, how much should I buy") is a
reporting/planning concern the human raised while thinking out loud — already covered by this
project's own "reporting is deferred" scope decision (`CLAUDE.md`'s "Do not" list). Not a `sales`
document, not built here.

This keeps every piece of prior investment intact: `accounting.payment_allocation` was explicitly
built generic enough to serve this ("this is why the same mechanism will serve a future AR side...
without any schema change" — `PaymentAllocation`'s own javadoc), `inventory`'s FEFO reservation
mechanism was explicitly built in plan 11 "so sales could consume it later," and
`customer.CreditPolicyQuery` already exists specifically for this credit check. Confirmed open
questions this phase resolves:
- **Q-3 (credit-limit enforcement point)**: at `SalesOrder.confirm()` — exactly as the spec always
  said, now actually built (the instant path reaches `confirm()` too, just immediately).
- **No credit limit set on a customer → unlimited credit** (confirmed with the human) — a new or
  unconfigured customer isn't blocked; the risk of forgetting to set a real limit is accepted as the
  simpler, more usable default.
- **`SalesOrderLine` pricing**: entered by hand per line, same as `purchasing`'s own PO-line
  `unitCost` — `catalog.PriceQuery` only supports one flat price per product with no customer/
  quantity tiers, so there is nothing meaningful to default from yet.

## In scope

- **`SalesOrder`** (mirrors `PurchaseOrder` exactly): `DRAFT → CONFIRMED → PARTIALLY_DELIVERED →
  DELIVERED`, plus `CLOSED` (from `PARTIALLY_DELIVERED`) and `CANCELLED` (from `DRAFT`/`CONFIRMED`).
  `confirm()` is the one synchronous checkpoint (rule 2): credit check
  (`outstandingReceivable(customerId) + order total ≤ creditLimit`, null limit = unlimited) then
  stock reservation via `inventory.ReservationService.reserve` per line (FEFO if the product is
  batch-tracked and no batch is specified).
- **`Delivery`** (mirrors `GoodsReceipt`): locks the confirmed `SalesOrder`, consumes its
  reservation(s) via `ReservationService.consume`, posts stock `ISSUE` movements, posts `Dr COGS /
  Cr Inventory` at the moving-weighted-average cost the stock ledger itself returns for the issue.
  Partial delivery allowed, same anti-double-fulfillment guard `PurchaseOrder.recordReceipt` already
  proves out (validate the *summed* request per order line, not line-by-line).
- **`SalesInvoice`** (mirrors `SupplierInvoice`): bills against one or more `DeliveryLine`s (can
  consolidate across several deliveries, or even multiple orders for one customer — same
  "distinct-lines-locked-sorted-by-id" concurrency guard `SupplierInvoiceService` already proves
  out). Posts `Dr AR_CONTROL[customer] / Cr Sales Revenue`. Never settles at creation.
- **`CustomerReceipt`** (mirrors `SupplierPayment`): settles exactly one `SalesInvoice`, by amount,
  via the now-generalized `PaymentAllocationService`. Posts `Dr Cash-or-Bank / Cr AR_CONTROL[customer]`.
- **`POST /sales-orders/quick-sale`**: one command, one transaction, orchestrating
  `SalesOrderService`/`DeliveryService`/`SalesInvoiceService` (and `CustomerReceiptService` if
  `amountPaidNow` is supplied) internally — the "instant sale" experience, built entirely from the
  same aggregates and services the staged flow uses. No parallel document type.
- **`RecurringOrderTemplate`**: a small, mutable, `@Version`-locked master-data record (customer,
  product, quantity, suggested price, a simple `DAILY`/`WEEKLY` + optional day-of-week frequency,
  `ACTIVE`/`PAUSED`/`ARCHIVED`) that a caller reads to pre-fill a `quick-sale` (or staged order)
  request. `SalesOrder` gains an optional `sourceTemplateId` for traceability only — no invariant
  depends on it, and nothing ever reads or writes it automatically.
- **Generalize `accounting.PaymentAllocationService.allocate`** to accept `customerId` OR
  `supplierId` (exactly one) instead of only `supplierId` — the table (`payment_allocation`) needed
  no change, only the write-path filter (AR lines are debit-normal; AP lines are credit-normal).
- **New `accounting.CustomerExposureQuery.statementFor`** + `CustomerStatementLine` — mirrors
  `SupplierExposureQuery.statementFor`/`SupplierStatementLine` exactly (same `UNION ALL` shape
  already proven this session, swapping `AR_CONTROL`/`customer_id`/`debit` for
  `AP_CONTROL`/`supplier_id`/`credit`).
- `SalesPermission`/`SalesPermissionCatalog`, `SalesError`, `RequiredAccounts`/`SalesValidation`/
  `SalesMetrics`/`PaymentStatusReader` — each a direct mirror of `purchasing`'s own equivalent.
- Full test coverage mirroring `purchasing`'s own file set and depth (see Tests below) — this
  module inherits every lesson learned auditing `purchasing`/plan 13 (the reversed-entry-still-
  payable class of bug, the statement-mislabels-a-reversal class of bug, the archived-account-breaks-
  a-read class of bug) rather than reintroducing any of them.

## Out of scope

- Quotations (spec's own §10.2 already says these are optional/off by default — not built).
- VAT/tax on sales invoices — deferred to v2/backlog (`docs/core/research/vat-tax-architecture.md`).
  `SalesInvoice` posts net amount only.
- Automatic generation of sales from a `RecurringOrderTemplate` — no scheduler, no cron, no
  workflow engine (`CLAUDE.md`'s own "Do not" list). The template is a manual prefill only.
- Demand forecasting / purchasing-planning drafts — a reporting concern, already deferred
  project-wide.
- Returns, credit notes, multi-currency — already project-wide deferred (`CLAUDE.md`). A customer
  return, when it happens, is a `stock_movement` reason code on a plain adjustment, exactly like
  `CUSTOMER_RETURN` is already recorded as being handled (spec Q-6, already resolved this way).
- Customer-tiered or quantity-break pricing — `catalog.PriceQuery` publishes one flat price only;
  `SalesOrderLine.unitPrice` is always caller-supplied, matching `purchasing`'s own PO-line pattern.
- POS/offline operation (Q-2, already "nothing in V1").
- A UI. API + data model only, same as the rest of this project so far.

## Schema — `V14__sales.sql`

New Flyway version: `V12` is reserved for a still-deferred `V12__seed_accounting.sql`, `V13` is
`purchasing`'s — `sales` is `V14`.

```sql
-- sales_order / sales_order_line — the one mutable, versioned aggregate in this module (mirrors
-- purchase_order exactly, same reasoning: it is the only document here with a draft/confirm
-- lifecycle before anything is final).
CREATE TABLE sales.sales_order (
    id                 uuid PRIMARY KEY DEFAULT uuidv7(),
    organization_id    uuid NOT NULL,
    branch_id          uuid NOT NULL,
    warehouse_id       uuid NOT NULL,
    customer_id        uuid NOT NULL,
    source_template_id uuid,                       -- nullable, traceability only, no FK enforcement needed beyond same-schema
    order_no           varchar(30) NOT NULL,
    status             varchar(20) NOT NULL DEFAULT 'DRAFT',
    occurred_at        timestamptz NOT NULL,
    memo               varchar(500),
    created_at         timestamptz NOT NULL DEFAULT now(),
    created_by         uuid,
    version            bigint NOT NULL DEFAULT 0,
    CONSTRAINT sales_order_no_unique UNIQUE (organization_id, order_no),
    CONSTRAINT sales_order_status_valid CHECK (status IN
        ('DRAFT','CONFIRMED','PARTIALLY_DELIVERED','DELIVERED','CLOSED','CANCELLED'))
);
CREATE TABLE sales.sales_order_line (
    id                 uuid PRIMARY KEY DEFAULT uuidv7(),
    sales_order_id     uuid NOT NULL REFERENCES sales.sales_order (id),
    line_no            smallint NOT NULL,
    product_id         uuid NOT NULL,
    uom_id             uuid NOT NULL,
    ordered_quantity   numeric(19,6) NOT NULL,
    delivered_quantity numeric(19,6) NOT NULL DEFAULT 0,
    unit_price         numeric(19,4) NOT NULL,
    version            bigint NOT NULL DEFAULT 0,
    CONSTRAINT sales_order_line_unique UNIQUE (sales_order_id, line_no)
);

-- delivery / delivery_line — append-only, mirrors goods_receipt/goods_receipt_line exactly,
-- including reversal-of-a-delivery support (a delivered quantity mis-recorded is reversed the same
-- way a GRN is, before anything downstream — an invoice — has billed against it).
CREATE TABLE sales.delivery ( -- id, organization_id, branch_id, warehouse_id, sales_order_id, delivery_no,
    -- reversal_of_id (nullable, self-FK), occurred_at, memo, created_at, created_by — forbid_mutation()
);
CREATE TABLE sales.delivery_line ( -- id, delivery_id, sales_order_line_id, line_no, product_id, uom_id,
    -- batch_id (NIL_BATCH sentinel, mirrors direct_purchase_line), quantity, unit_cost (the moving-
    -- average value the stock ledger returned for this issue) — forbid_mutation()
);

-- sales_invoice / sales_invoice_line — append-only, mirrors supplier_invoice/supplier_invoice_line:
-- each line references a delivery_line, quantity may not exceed what that line still has unbilled.
CREATE TABLE sales.sales_invoice ( -- id, organization_id, branch_id, customer_id, invoice_no,
    -- occurred_at, memo, created_at, created_by — forbid_mutation()
);
CREATE TABLE sales.sales_invoice_line ( -- id, sales_invoice_id, delivery_line_id, line_no, quantity,
    -- unit_price — forbid_mutation()
);

-- customer_receipt — append-only, mirrors supplier_payment exactly. No "which invoice" column —
-- that link lives once, durably, in accounting.payment_allocation, resolved via the existing
-- LedgerQuery.entriesForDocument bridge (the same reasoning plan 12/13 already used).
CREATE TABLE sales.customer_receipt ( -- id, organization_id, branch_id, customer_id, receipt_no,
    -- amount, payment_method, reference, occurred_at, memo, created_at, created_by — forbid_mutation()
);

-- recurring_order_template — mutable master data, NOT a ledger. A saved prefill, nothing more.
CREATE TABLE sales.recurring_order_template ( -- id, organization_id, branch_id, warehouse_id,
    -- customer_id, product_id, uom_id, quantity, unit_price (nullable), frequency ('DAILY'|'WEEKLY',
    -- CHECK), day_of_week (smallint 1-7, nullable, only meaningful with WEEKLY), status
    -- ('ACTIVE'|'PAUSED'|'ARCHIVED', CHECK), memo, created_at, created_by, updated_at, updated_by,
    -- version
);
```

`forbid_mutation()` trigger on every append-only table (`sales_order_line` is the one line entity
that's mutable — it tracks `delivered_quantity` the same way `purchase_order_line` tracks
`received_quantity`; every other table above is append-only).

**New small enum**: `sales.api.type.PaymentMethod` (`CASH`, `BANK_TRANSFER`, `MOBILE_BANKING`,
`CHEQUE`) — a deliberate small duplicate of `purchasing.api.type.PaymentMethod`, not a shared import:
`sales` and `purchasing` never reference each other (rule/no cycles), so this cannot be shared from
purchasing's own published type even though it's technically `api/`. Same accepted-duplication
tradeoff `CLAUDE.md` already documents for `customer`/`supplier`.

## Aggregates and services

- **`SalesOrder.confirm()`**: the one synchronous checkpoint. Credit check first
  (`customerExposure.outstandingReceivable(orgId, customerId).add(this.total()) .compareTo(creditLimit) > 0`
  → `SALES.CREDIT_LIMIT_EXCEEDED`, 409 — skipped entirely if `creditPolicy.creditLimitOf(customerId)`
  is empty), then reserve every line via `ReservationService.reserve(new ReserveStockCommand(
  warehouseId, productId, null, orderedQuantity, "SALES_ORDER", orderId, lineId, expiresAt))`. Status
  → `CONFIRMED`.
- **`DeliveryService.doDeliver`**: locks the confirmed `SalesOrder` (`findForUpdate`, mirrors
  `PurchaseOrderRepository`'s own), sums the incoming request *by line* first exactly like
  `PurchaseOrder.recordReceipt` (closes the identical same-request-double-claim bypass), validates
  against `orderedQuantity - deliveredQuantity` per line, then for each line calls
  `ReservationService.consume(reservationId, new ConsumeReservationCommand(quantity, "DELIVERY",
  deliveryId, occurredAt))` — the returned `StockMovementView` carries the moving-average cost used,
  which becomes the `DeliveryLine.unitCost` and drives the `Dr COGS / Cr Inventory` posting.
- **`SalesInvoiceService.doRecord`**: locks every distinct referenced `DeliveryLine`, sorted by id
  (identical deadlock-avoidance reasoning `SupplierInvoiceService` already proves out), validates
  quantity against `deliveryLineQuantity - alreadyBilled`, posts `Dr AR_CONTROL[customer] (gross) /
  Cr Sales Revenue (gross)`.
- **`CustomerReceiptService.doRecord`**: resolves the caller-named `saleInvoiceId` to its journal
  entry via `ledger.entriesForDocument("SALES_INVOICE", invoiceId)`, finds the one
  `AR_CONTROL`-debiting line tagged with `command.customerId()` (else `SALES.INVOICE_NOT_FOUND`, 404,
  rule 16 — indistinguishable whether foreign, fake, or not payable), posts `Dr Cash-or-Bank / Cr
  AR_CONTROL[customer]`, then calls `allocations.allocate(receiptEntryId, invoiceEntryId, customerId,
  null, amount, allocatedBy)`.
- **`QuickSaleService.sell(QuickSaleCommand)`** — the one new orchestrating method, one transaction:
  1. `SalesOrder.record(...)` (status `DRAFT`) from the command's lines, `salesOrders.saveAndFlush`.
  2. `salesOrderService.confirm(orderId)` — credit check + reserve, inline (not a second HTTP call;
     calling the service method directly, same transaction).
  3. `deliveryService.doDeliver(orderId, allLinesInFull)` — consumes every reservation just made.
  4. `salesInvoiceService.doRecord(...)` against every `DeliveryLine` just created.
  5. If `command.amountPaidNow() != null && amountPaidNow.signum() > 0`:
     `customerReceiptService.doRecord(...)` against the invoice just created, for that amount.
  One idempotency key covers the whole orchestration (`sales.quickSale.sell`) — a replay must
  produce zero new rows across all four tables, not just the outermost one.
- **Generalized `AllocationServiceImpl.allocate(paymentJournalEntryId, invoiceJournalEntryId,
  customerId, supplierId, amount, allocatedBy)`**: exactly one of `customerId`/`supplierId` non-null
  (else `IllegalArgumentException` — a programming-error guard, mirrors `PaymentAllocation`'s own
  constructor style). Filters `invoiceEntry.getLines()` by whichever id is given; sums `getDebit()`
  for a customer match (AR is debit-normal), `getCredit()` for a supplier match (AP is credit-normal,
  today's existing behavior, unchanged). Everything else in `AllocationServiceImpl` — the
  `findForUpdate` lock, the `existsByReversalOfId` guard (this session's own CRITICAL fix), the
  remaining-balance math — is already partner-agnostic and needs no change. Update
  `SupplierPaymentService`'s one existing call site to pass `null` for `customerId`.
- `SalesOrder`/`Delivery`/`SalesInvoice`/`CustomerReceipt` post with `sourceDocType` values
  `"SALES_ORDER"` (used only for traceability, never posts a journal entry itself), `"DELIVERY"`,
  `"SALES_INVOICE"`, `"RECEIPT"` — `"RECEIPT"`, not `"PAYMENT"`, to stay unambiguous from
  `purchasing`'s own `"PAYMENT"` string inside the one shared `journal_entry` table.
- `ENTRY_HAS_ALLOCATIONS` / `ALREADY_REVERSED` reversal guards are already fully generic
  (`payment_allocation` was never AP-specific) — `sales` inherits both for free, including this
  session's CRITICAL fix (a reversed invoice can no longer be paid) with zero new code.

## New reads

```java
// accounting/api/query/CustomerExposureQuery.java — new method alongside outstandingReceivable
List<CustomerStatementLine> statementFor(UUID organizationId, UUID customerId, Instant from, Instant to);
```
`CustomerStatementLine` mirrors `SupplierStatementLine` field-for-field. Implementation mirrors
`LedgerQueryImpl.SUPPLIER_STATEMENT_SQL` exactly: sale-row branch keys on `AR_CONTROL`/`customer_id`/
`jl.debit > 0`/`source_doc_type = 'SALES_INVOICE'`; receipt-row branch keys on `AR_CONTROL`/
`customer_id`/`jl.credit > 0`/`source_doc_type = 'RECEIPT'`. `allocationsFor`/`entryForPayment` are
already generic — reused unchanged.

Exposed as `GET /api/v1/customers/{customerId}/statement?from=&to=` (`SalesPermission.READ` @
organization), delegating straight into the `accounting` query — mirrors `SupplierStatementController`.

## API surface and error codes

- `POST /api/v1/sales-orders` (create, `DRAFT`) · `POST .../{id}/confirm` · `POST .../{id}/cancel` ·
  `POST .../{id}/close` · `GET .../{id}` · `GET ?organizationId=`
- `POST /api/v1/deliveries` · `POST .../{id}/reverse` · `GET .../{id}`
- `POST /api/v1/sales-invoices` · `GET .../{id}`
- `POST /api/v1/customer-receipts` · `GET .../{id}`
- `POST /api/v1/sales-orders/quick-sale` — the orchestrated instant path
- `POST /api/v1/recurring-order-templates` · `PATCH .../{id}` · `GET .../{id}` · `GET ?customerId=`
- `GET /api/v1/customers/{customerId}/statement?from=&to=`

| Code | Module | Problem | Meaning |
|---|---|---|---|
| `SALES.CREDIT_LIMIT_EXCEEDED` | sales | CONFLICT | confirming this order would take the customer's outstanding receivable past their credit limit |
| `SALES.SALES_ORDER_NOT_FOUND` / `NOT_DRAFT` / `NOT_CONFIRMED` / `ALREADY_CLOSED` / `ALREADY_CANCELLED` / `CANNOT_CANCEL_PARTIALLY_DELIVERED` / `CANNOT_CLOSE_NOTHING_DELIVERED` | sales | NOT_FOUND / CONFLICT | mirrors `PurchaseOrder`'s own lifecycle codes exactly |
| `SALES.OVER_DELIVERY` | sales | CONFLICT | a delivery would take a line's total delivered quantity above what was ordered |
| `SALES.DELIVERY_NOT_FOUND` / `ALREADY_REVERSED` / `CANNOT_REVERSE_A_REVERSAL` | sales | NOT_FOUND / CONFLICT | mirrors `GoodsReceipt`'s own |
| `SALES.DELIVERY_ALREADY_INVOICED` | sales | CONFLICT | mirrors `GOODS_RECEIPT_ALREADY_INVOICED` |
| `SALES.SALES_INVOICE_NOT_FOUND` / `INVOICE_EXCEEDS_DELIVERY` | sales | NOT_FOUND / CONFLICT | mirrors `SupplierInvoice`'s own |
| `SALES.INVOICE_NOT_FOUND` (as a *paid-document* lookup failure on `CustomerReceipt`) | sales | NOT_FOUND | rule 16 — identical whether foreign, fake, or not payable |
| `SALES.CUSTOMER_INACTIVE` / `PRODUCT_INACTIVE` / `WAREHOUSE_INACTIVE` / `WAREHOUSE_NOT_FOUND` / `BRANCH_INACTIVE` | sales | CONFLICT / NOT_FOUND | mirrors `PurchasingValidation`'s own checks |
| `SALES.RECURRING_ORDER_TEMPLATE_NOT_FOUND` | sales | NOT_FOUND | — |
| `SALES.REQUIRED_ACCOUNT_NOT_CONFIGURED` | sales | CONFLICT | mirrors `RequiredAccounts`'s own |

## Every file by path

Mirrors `purchasing`'s own tree 1:1 (see that module for the exact per-file precedent each one
below is copying):

**New, `sales` module:**
- `api/type/SalesOrderStatus.java`, `PaymentStatus.java`, `PaymentMethod.java`
- `internal/domain/SalesOrder.java`, `SalesOrderLine.java`, `Delivery.java`, `DeliveryLine.java`,
  `SalesInvoice.java`, `SalesInvoiceLine.java`, `CustomerReceipt.java`, `RecurringOrderTemplate.java`
- `internal/service/SalesOrderService.java`, `DeliveryService.java`, `SalesInvoiceService.java`,
  `CustomerReceiptService.java`, `QuickSaleService.java`, `RecurringOrderTemplateService.java`,
  `RequiredAccounts.java`, `SalesValidation.java`, `SalesMetrics.java`, `PaymentStatusReader.java`
- `internal/service/command/*` — one per command, mirrors `purchasing`'s flat layout
- `internal/web/*Controller.java` (one per aggregate + `SalesStatementController.java`), plus
  `request/`, `response/` packages
- `internal/persistence/*Repository.java` — one per aggregate, `findForUpdate` on `SalesOrder`
- `internal/error/SalesError.java`
- `internal/permission/SalesPermission.java`, `SalesPermissionCatalog.java`
- `package-info.java`

**Edited, `accounting`:**
- `api/command/PaymentAllocationService.java` — `allocate` signature gains `customerId`
- `internal/service/AllocationServiceImpl.java` — branch on customer/supplier
- `internal/service/SupplierPaymentService.java`'s caller — no, this is `purchasing`; the one edit
  in `purchasing` itself: `purchasing/internal/service/SupplierPaymentService.java` — pass `null`
  for the new `customerId` parameter
- `api/query/CustomerExposureQuery.java` — add `statementFor`
- `api/view/CustomerStatementLine.java` (new)
- `internal/service/LedgerQueryImpl.java` — implement `statementFor` for AR

**New migration:**
- `core/src/main/resources/db/migration/V14__sales.sql`

**Regenerate:**
- `docs/core/api/error-catalog.md`, `docs/core/api/permission-catalog.md`

## Tests, and which of the nine they touch

- **Test 4 (concurrency):** two concurrent `Delivery`s each requesting a `SalesOrderLine`'s full
  remaining capacity (mirrors `PurchasingConcurrencyIT.concurrentOverReceiptIsRacedNotDoubleApplied`);
  two concurrent `SalesInvoice`s billing the same `DeliveryLine`'s full quantity; two concurrent
  `CustomerReceipt`s targeting the same invoice's remaining balance (mirrors this session's own
  `concurrentPaymentsAgainstTheSameInvoiceAreRacedNotDoubleAllocated`); two concurrent `quick-sale`
  calls for the last unit of stock — exactly one succeeds, the other gets `INVENTORY.INSUFFICIENT_STOCK`
  from the reservation step, nothing partially written.
- **Test 5 (idempotency):** replaying `quick-sale`'s key creates zero new rows across
  `sales_order`/`delivery`/`sales_invoice`/`customer_receipt`/`payment_allocation` — not just on the
  outermost table, the specific gap a naive idempotency wrapper around only the top-level command
  could miss.
- **Test 6 (isolation):** cross-organization `SalesOrder`/`Delivery`/`SalesInvoice`/`CustomerReceipt`/
  template reads are 404, identical code whether foreign or fake (rule 16) — mirrors
  `PurchasingIsolationIT` exactly, plus the new statement-endpoint isolation test this session added
  on the purchasing side.
- **Test 7 (immutability):** every append-only table above rejects `UPDATE`/`DELETE` — proven, not
  asserted, exactly like `AccountingDatabaseIT.paymentAllocationIsAppendOnly` this session.
- Unit (`SalesRulesTest`, no database): `SalesOrder` lifecycle transitions; `recordDelivery`'s
  summed-by-line double-claim guard (direct analog of `PurchaseOrderRulesTest`'s own); credit-limit
  math with a null limit (unlimited) and with a real limit (boundary-exact accepted, one over
  refused); `RecurringOrderTemplate`'s own field validation.
- Integration (`SalesApiIT`): the staged path end to end (order → confirm → two partial deliveries →
  one consolidated invoice across both → two partial receipts → `PAID`); the `quick-sale` path end
  to end (one call, stock decreases, AR briefly then immediately clears if `amountPaidNow` covers
  it); a `quick-sale` left partially unpaid, settled later by an ordinary `CustomerReceipt`; a
  reversed `Delivery`'s invoice can no longer be created against it (mirrors
  `GOODS_RECEIPT_ALREADY_INVOICED`); a reversed `SalesInvoice` can no longer be paid (this session's
  own CRITICAL-fix regression test, mirrored); `statementFor` shows every sale and receipt
  chronologically with correct running outstanding.
- **`AccountingPublishedApiIT`**: raw-SQL-seeded tests for the generalized `allocate(...,
  customerId, ...)` path and the new `statementFor`/AR branch — this project's own explicit rule
  ("every `api/query`/`api/command` method gets a test seeded with raw SQL"), which this session's
  own audit found violated on the AP side after plan 13 and had to add retroactively; not repeating
  that gap here.
- **Test 3 / Test 9**: trial balance zero, and the full purchase→sale cycle (this phase's own stated
  exit criterion in `PROGRESS.md`) — stock in via `purchasing`, stock out via `sales`, AP and AR and
  trial balance all correct together.

## How the human verifies it by hand

```bash
# Staged path: a shop orders today, gets delivered over two days, billed once, pays in full.
curl -X POST .../sales-orders -H "Idempotency-Key: $(uuidgen)" -d \
  '{"organizationId":"...","branchId":"...","warehouseId":"...","customerId":"'$SHOP'",
    "occurredAt":"2026-09-22T09:00:00Z",
    "lines":[{"productId":"'$MILK'","uomId":"...","quantity":100,"unitPrice":70}]}'
# -> id = $SO1, status = DRAFT
curl -X POST .../sales-orders/$SO1/confirm -H "Idempotency-Key: $(uuidgen)"
# -> status = CONFIRMED (credit checked, stock reserved)
curl -X POST .../deliveries -H "Idempotency-Key: $(uuidgen)" -d \
  '{"salesOrderId":"'$SO1'", "lines":[{"salesOrderLineId":"...","quantity":60}]}'
# -> stock -60, Dr COGS/Cr Inventory posted
curl -X POST .../sales-invoices -H "Idempotency-Key: $(uuidgen)" -d \
  '{"customerId":"'$SHOP'","lines":[{"deliveryLineId":"...","quantity":60,"unitPrice":70}]}'
# -> id = $INV1, AR +4200, paymentStatus = UNPAID
curl -X POST .../customer-receipts -H "Idempotency-Key: $(uuidgen)" -d \
  '{"customerId":"'$SHOP'","amount":4200,"paymentMethod":"BANK_TRANSFER",
    "occurredAt":"2026-09-25T09:00:00Z","salesInvoiceId":"'$INV1'"}'
# -> GET /sales-invoices/$INV1 now shows paymentStatus = PAID

# Instant path: a walk-in buys 5L milk, pays cash on the spot, one call.
curl -X POST .../sales-orders/quick-sale -H "Idempotency-Key: $(uuidgen)" -d \
  '{"organizationId":"...","branchId":"...","warehouseId":"...","customerId":"'$WALKIN'",
    "occurredAt":"2026-09-22T14:00:00Z",
    "lines":[{"productId":"'$MILK'","uomId":"...","quantity":5,"unitPrice":75}],
    "amountPaidNow":375}'
# -> one response: order+delivery+invoice+receipt all created, paymentStatus = PAID, stock -5

curl .../customers/$SHOP/statement?from=2026-09-22&to=2026-09-25
# -> the sale and the receipt, dated, correct running outstanding

# Recurring template: customer A gets 5kg every Monday.
curl -X POST .../recurring-order-templates -H "Idempotency-Key: $(uuidgen)" -d \
  '{"customerId":"'$CUSTA'","productId":"'$MILK'","uomId":"...","quantity":5,
    "frequency":"WEEKLY","dayOfWeek":1}'
# -> saved; each Monday, read it back and feed its fields into a quick-sale call — no automation
```

## Resolved questions (human, 2026-09-24)

- **Price source** — manual entry was right for this plan; the business needs a fixed price per
  customer, auto-filled but editable, with history. → **plan 16**.
- **Walk-in customers** — a "Walk-in / Cash Customer" record by convention, or a new customer created
  at the counter with phone lookup. → **plan 16**.
- **Template frequency** — DAILY/WEEKLY is not enough (per-weekday quantities, month days, specific
  dates), one template per customer, no automatic orders. → **plan 16**.
- **Statement permission** — `SALES.READ`, as built. Kept.

## Corrected while implementing

Deviations from this plan as written, each recorded where it was decided (PROGRESS decision log):

- **Receipts name what they pay** with `paidDocumentType`/`paidDocumentId` (`api/type/PaidDocumentType`)
  instead of `salesInvoiceId`; the planned `SALES.INVOICE_NOT_FOUND` shipped as
  `SALES.PAID_DOCUMENT_NOT_FOUND`, plus `SALES.PAID_DOCUMENT_NOT_PAYABLE` for a free invoice (round 7).
- **Statement**: `CustomerStatementController` + `CustomerStatementService` (not a controller calling
  accounting directly as `SalesStatementController`); it needs `organizationId`; an unknown or foreign
  customer is 404 `SALES.CUSTOMER_NOT_FOUND` (round 6).
- **Recurring templates**: `PUT` plus `/pause`, `/resume`, `/archive` instead of `PATCH`; the list
  needs `organizationId` as well as `customerId`.
- **Error codes this plan did not list**: `DELIVERY_LINE_NOT_INVOICEABLE`, `QUICK_SALE_*`,
  `RECURRING_ORDER_TEMPLATE_*`, `QUANTITY_BELOW_BASE_UNIT_PRECISION`, `CUSTOMER_NOT_FOUND`.
- **Published methods added to other modules for this plan**: `PostingService.requireOpenPeriod`,
  `ReservationService.lockCandidateBalances`, `accounting.api.type.SourceDocType`.
- **Helper placement.** `SalesValidation`, `SalesRequiredAccounts`, `SalesPaymentStatusReader` and
  `SalesMetrics` are package-private collaborators of the services and live in `internal/service`
  with them — the same layout as `purchasing`; guide §1 has no package for them, and giving each a
  package of its own would create four one-file packages. `web/request/DocumentLimits` holds the
  line cap its request records reference, next to them.
- **Response records** moved from `web/response` to guide §1's `web/view` (plan 15).
- **Exact UoM pricing** (plan 15): order lines keep the quote as placed (`entered_quantity`,
  `entered_unit_price`); invoice lines store `line_total`; an invoice line's `unitPrice` is optional.
- Tests were split per document (`SalesOrderApiIT`, `DeliveryApiIT`, `SalesInvoiceApiIT`, …)
  rather than one `SalesApiIT`.

## Open questions

- None.
