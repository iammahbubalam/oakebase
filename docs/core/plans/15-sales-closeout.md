# Plan 15 — `sales` close-out: exact UoM pricing, and the DoD items that stop plan 14 being "done"

Status: **proposed — awaiting approval.**

## Goal

Close plan 14. After this plan the eighth audit round's verdict ("0 blockers, 0 majors; not done
only because of the UoM money bug and DoD §0/§1/§5 paperwork") has nothing left in its list 1.

## In scope

1. **UoM money bug — option A (chosen by the human, 2026-09-24).** Keep the price the customer was
   quoted, in the unit they ordered in, and derive every amount from it, rounding once.
2. **Plan 14 open questions** recorded with the human's answers.
3. **Unrecorded deviations** from plan 14 recorded.
4. `sales/internal/web/response` → `web/view` (guide §1).
5. A recorded reason for the helper `@Component`s in `internal/service` and for `web/request/DocumentLimits`.
6. Drop V14's three redundant indexes.
7. Raw-SQL-seeded test for `PostingService.requireOpenPeriod` (CLAUDE.md published-API rule).
8. Round 8's three minors: stale `resolvePaidDocument` javadoc, rule-16 test for the new 409,
   `JournalEntry.REVERSAL` alias.

## Out of scope

Customer price lists, phone lookup, flexible schedules — **plan 16**. `purchasing`'s own
`web/response` (same rename, separate module; recorded in BACKLOG). Anything in BACKLOG.

## 1. The UoM bug, precisely

Today `SalesOrderService.doCreate` converts `3 DOZEN @ 100` into `36 PIECE @ 8.3333` (price rounded
to money scale) and every later amount is `base quantity × rounded base price` → **299.9988**.

**Fix:** the order line keeps the quote as entered; amounts are computed from it.

`V14__sales.sql` is **edited in place** — this project's pre-launch convention (PROGRESS 2026-08-27,
2026-09-03; V2/V4/V6/V10/V13 all edited the same way). Nothing is in production, so there is no data
to backfill and no `ALTER` migration: the new columns go straight into the `CREATE TABLE` statements.
This also sidesteps `sales_invoice_line`'s append-only trigger, which would block a backfill `UPDATE`.

```sql
-- sales_order_line, added to CREATE TABLE:
    entered_quantity   numeric(19, 6) NOT NULL,   -- in uom_id, as the customer ordered
    entered_unit_price numeric(19, 4) NOT NULL,   -- per uom_id unit, as quoted
    CONSTRAINT sales_order_line_entered_quantity_positive CHECK (entered_quantity > 0),
    CONSTRAINT sales_order_line_entered_price_not_negative CHECK (entered_unit_price >= 0),

-- sales_invoice_line, added to CREATE TABLE:
    line_total         numeric(19, 4) NOT NULL,   -- the amount this line bills; summed, never re-derived
    CONSTRAINT sales_invoice_line_total_not_negative CHECK (line_total >= 0),

-- removed: sales_order_line_order_idx, delivery_line_delivery_idx, sales_invoice_line_invoice_idx
-- (each a prefix of that table's composite unique constraint — DoD §5)
```

**Aggregate rules (`SalesOrderLine`):**
- `lineTotal()` = round(`entered_quantity × entered_unit_price`, 4) — 3 × 100 = **300.0000**.
- `amountFor(baseQuantity)` = round(`baseQuantity × entered_quantity × entered_unit_price /
  ordered_quantity`, 4) — the price of part of the line, from the quote, rounded once.
- The **last** billing of a line takes the remainder (`lineTotal − already billed`), so partial
  invoices always add up to exactly the line total.

**Where amounts come from after the fix:**

| Use | Before | After |
|---|---|---|
| Order total / credit check | ordered × rounded base price | Σ `lineTotal()`; credit exposure uses `amountFor(uninvoiced)` |
| Quick-sale invoice | delivered × rounded base price | `amountFor(delivered)` → stored `line_total` |
| Staged invoice, no price given | (price required today) | `amountFor(quantity)` from the order line — **`unitPrice` becomes optional** |
| Staged invoice, price given | quantity × price | unchanged (explicit override), stored in `line_total` |
| Invoice total / AR posting | Σ quantity × price | Σ stored `line_total` — no re-derivation |

`unit_price` on the order line stays (per base unit, display and delivery-screen use).

## 2–8. Paperwork

- **Plan 14 open questions → answered (human, 2026-09-24):**
  1. Price source: manual only today → customer price list with auto-fill, editable — **plan 16**.
  2. Walk-in: a "Walk-in / Cash Customer" record by convention, or a new customer created at sale
     time with phone lookup — **plan 16**.
  3. Template frequency: DAILY/WEEKLY is not enough (weekday sets, month dates, specific dates) —
     **plan 16**.
  4. Statement permission: `SALES.READ` — kept.
- **Deviations section** added to plan 14 and a PROGRESS line: `SALES.INVOICE_NOT_FOUND` shipped as
  `PAID_DOCUMENT_NOT_FOUND` / `PAID_DOCUMENT_NOT_PAYABLE`; `PaidDocumentType`;
  `CustomerStatementService` + `CustomerStatementController`; the error codes the plan didn't list;
  the new published methods (`PostingService.requireOpenPeriod`, `ReservationService.lockCandidateBalances`,
  `SourceDocType`); statement's unknown customer → 404 `CUSTOMER_NOT_FOUND`.
- **Helper placement** recorded in plan 14's deviations: `SalesValidation`, `SalesRequiredAccounts`,
  `SalesPaymentStatusReader`, `SalesMetrics` stay in `internal/service` (package-private collaborators
  of the services, mirroring `purchasing`); `DocumentLimits` stays next to the requests it bounds.
- **Rename** `web/response` → `web/view` (10 records, package + imports only).

## Files

`db/migration/V14__sales.sql` (edited in place) · `SalesOrderLine`, `SalesOrder`,
`SalesOrderLineSpec`, `SalesInvoiceLine`, `SalesInvoice` · `SalesOrderService` (doCreate, credit
check), `SalesInvoiceService` (optional price, `line_total`), `QuickSaleService`,
`SalesOrderRepository` (exposure query) · `web/request/SalesInvoiceLineItemRequest` (`unitPrice`
optional) · 10 files moved to `web/view` · `CustomerReceiptService` (javadoc), `JournalEntry` ·
`docs/core/plans/14-sales.md`, `PROGRESS.md`, `BACKLOG.md`, generated catalogs.

## Tests

- `SalesRulesTest`: 3 DOZEN @ 100 → `lineTotal` 300.0000; `amountFor` of 1/3 = 100.0000; three
  partial billings sum exactly to the line total (remainder rule).
- `SalesLedgerIntegrityIT`: quick sale of 3 DOZEN @ 100 paid 300 → invoice 300.0000, PAID, AR 0,
  trial balance 0 (**fails today** with 299.9988). Staged order → deliver → invoice with no price →
  300.0000. Credit check uses 300, not 299.9988.
- `AccountingPublishedApiIT`: `requireOpenPeriod` — raw-SQL open / closed / no-period.
- `CustomerReceiptApiIT`: another customer's free invoice → 404 `PAID_DOCUMENT_NOT_FOUND`.
- Nine-tests impact: 3 (trial balance) and 9 (end-to-end) re-run green; 7 (immutability) still
  holds on `sales_invoice_line`.

## How the human verifies it by hand

```bash
# UoM 'DOZEN' with factor 12 to the product's base 'PIECE'; then:
curl -X POST .../sales-orders/quick-sale -H "Idempotency-Key: $(uuidgen)" -d '{... "lines":[
  {"productId":"'$P'","uomId":"'$DOZEN'","quantity":3,"unitPrice":100}],
  "amountPaidNow":300,"paymentMethod":"CASH"}'
# -> invoice.total 300.0000, paymentStatus PAID
# (today: the invoice is 299.9988, so paying 300 is refused as an over-allocation)
```
```sql
SELECT line_total FROM sales.sales_invoice_line ORDER BY created_at DESC LIMIT 1;  -- 300.0000
```

## Open questions

- None. (Editing V14 means a local database must be rebuilt — `docker compose down -v` or equivalent —
  exactly as after every previous pre-launch migration edit.)
