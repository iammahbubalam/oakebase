# Plan 13 — every purchase becomes a payable invoice; payments settle one invoice at a time; supplier statement

Status: approved 2026-09-21, implemented and shipped same day. `./mvnw verify` — 960 tests green
(338 unit, 622 integration). See `docs/core/PROGRESS.md`'s 2026-09-21 decision log entry for the
full implementation summary.

## Context

Revised after the human rejected a first draft's automatic FIFO rollover. The real requirement,
now confirmed precisely: **every purchase — formal (registered supplier) or informal (a farmer, no
paperwork) — must create a payable "invoice" (a debt).** A payment is always a separate, explicit
act that settles exactly one specific invoice, by amount, possibly in several installments over
time (partial payments accumulate against that one invoice until it reaches 100%). No automatic
distribution across multiple open invoices, ever — the human wants to see and control exactly which
purchase each payment closes. On top of this, a clear supplier statement: every purchase (date,
amount) and every payment (date, amount, which invoice) for a supplier, in one place.

This replaces an earlier `amountPaidNow`/FIFO-allocation draft entirely — that design was abandoned
before any code existed, not layered on top of. `accounting.payment_allocation` (built in
`V10__accounting.sql`, unused since) is still the right table for the one-payment-settles-one-invoice
link; it's simply populated by an explicit, caller-specified target instead of an automatic
oldest-first scan.

**Confirmed with the human:**
1. Every purchase always creates debt first; the payment is always a separate step, even if
   recorded the same minute (a same-day cash farmer purchase becomes two calls: create the purchase,
   then immediately pay it in full).
2. One payment settles exactly one invoice — never split across several.
3. Paying more than an invoice's remaining balance is rejected outright, not converted to a credit.
4. A dedicated supplier-statement read is in scope now.
5. Reversing any journal entry that a `payment_allocation` row already references (either as the
   payment or the invoice) is blocked — forces a manual adjusting entry instead, the same shape as
   the existing `GOODS_RECEIPT_ALREADY_INVOICED` guard.

**Sales/AR is out of scope** — nothing customer-side is built; the accounting-side pieces stay
shaped so a symmetric AR version (customer receipt settles one sales invoice) is a clean addition
later, not a rewrite.

## In scope

- `DirectPurchase` restructured to **always** post `Dr Inventory / Cr AP_CONTROL[supplier]` for the
  full amount — it never settles at creation time anymore. `payment_method` is removed from
  `DirectPurchase` entirely (it's now meaningless there — the real payment method lives on whichever
  `SupplierPayment` later settles it).
- `SupplierPayment` gains a **required** target: which specific document it's paying
  (`paidDocumentType`: `SUPPLIER_INVOICE` | `DIRECT_PURCHASE`, `paidDocumentId`). Recording a payment
  resolves that document's own journal entry, locks it, computes its remaining balance, rejects if
  the payment would exceed it, and writes exactly one `payment_allocation` row.
- A new accounting-owned supplier-statement read: every purchase and every payment for a supplier,
  chronological, built entirely from `journal_entry`/`journal_line`/`payment_allocation` (accounting
  already owns all three — no new purchasing-side storage needed for this).
- The `ENTRY_HAS_ALLOCATIONS` reversal guard.
- `SupplierInvoiceResponse`/`DirectPurchaseResponse` gain computed `paymentStatus`
  (`UNPAID`/`PARTIALLY_PAID`/`PAID`) and `amountOutstanding`.

## Out of scope

- Any AR/customer/`sales` code.
- Splitting one payment across multiple invoices.
- Un-allocating/undoing a payment's settlement — a mis-recorded payment is a manual accounting fix,
  same as `SupplierInvoice` already having no reverse path.
- A UI. This is API + data model only, same as the rest of this project so far.

## Schema

**Edit `V13__purchasing.sql` in place** (this project's own confirmed pre-launch convention — see
`docs/core/PROGRESS.md` 2026-08-27/09-02/09-09 entries): drop `payment_method` and its `CHECK` from
`direct_purchase` entirely — a `DirectPurchase` never settles at creation anymore, so there is no
payment method to record at that point.

**No schema change on `purchasing.supplier_payment`.** Which document a payment settles is recorded
once, durably, in `accounting.payment_allocation` (already exists) — not duplicated onto the
purchasing-side table. The API request carries `paidDocumentType`/`paidDocumentId` as input; the
service resolves it to a journal entry via the already-existing
`LedgerQuery.entriesForDocument(sourceDocType, sourceDocId)` bridge and never stores it again on
`supplier_payment` itself (the same reasoning plan 12 already used to avoid a redundant
`journal_entry_id` column anywhere in `purchasing`).

No new tables — `accounting.payment_allocation` (append-only, `forbid_mutation()` already wired) is
reused exactly as built in `V10__accounting.sql`.

## Aggregates and services

- **`DirectPurchase.record(...)`**: drop `paymentMethod` parameter entirely. Always produces a
  single posting shape: `Dr Inventory (total) / Cr AP_CONTROL[supplier] (total)`.
  `DirectPurchaseService` drops its call to `RequiredAccounts.requireSettlementAccount` at creation
  time — it only ever needs `AccountRole.AP_CONTROL` now, resolved unconditionally.
- **`SupplierPaymentService.doRecord`**:
  1. Resolve `paidDocumentType`/`paidDocumentId` to its journal entry via
     `LedgerQuery.entriesForDocument(paidDocumentType, paidDocumentId)`. Must find exactly one
     AP_CONTROL-crediting line tagged with `command.supplierId()` — else
     `PURCHASING.PAID_DOCUMENT_NOT_FOUND` (404, rule 16 — indistinguishable whether the id is
     foreign or simply doesn't exist).
  2. Post the payment's own journal entry exactly as today — `Dr AP_CONTROL[supplier] / Cr
     Bank-or-Cash`, for the full payment amount. **Unchanged** — the control account itself doesn't
     care which invoice; only the allocation row below does.
  3. Call new `accounting.api.command.PaymentAllocationService.allocate(organizationId, supplierId,
     paymentJournalEntryId, invoiceJournalEntryId, amount, allocatedBy)`:
     - `journalEntryRepository.findForUpdate(invoiceJournalEntryId)` — **one** row lock, not a
       sorted multi-lock scan (a payment only ever targets one invoice, so there is only ever one
       row to lock).
     - `remaining = originalCreditAmount - sum(existing payment_allocation rows for this invoice
       entry)`.
     - if `amount > remaining`: throw `ACCOUNTING.ALLOCATION_EXCEEDS_REMAINING_BALANCE` (409) —
       nothing written. The whole transaction rolls back, including the payment's own journal entry
       from step 2 (rule 6: one command, one transaction).
     - else: insert exactly one `payment_allocation` row.
  4. `SupplierPaymentResponse` gains `paidDocumentType`/`paidDocumentId` (echoed back).
- **`JournalEntry`/`PostingServiceImpl.reverse()`**: gains the `ENTRY_HAS_ALLOCATIONS` guard as its
  first check — refuses if the entry is referenced by any `payment_allocation` row, either side.

Two concurrent payments targeting the **same** invoice serialize on the single lock in step 3 — the
second blocks until the first commits, re-reads the now-lower remaining balance, and correctly
accepts or rejects against it. Two payments for different invoices never contend.

## New read: supplier statement

```java
// accounting/api/query/SupplierExposureQuery.java — new method alongside outstandingPayable
List<SupplierStatementLine> statementFor(UUID organizationId, UUID supplierId,
                                          Instant from, Instant to);
```

`SupplierStatementLine(Instant occurredAt, String documentType, UUID documentId, String reference,
BigDecimal amount, BigDecimal amountPaid, BigDecimal amountOutstanding)` — one row per purchase
(`SUPPLIER_INVOICE`/`DIRECT_PURCHASE`, its own total/paid-so-far/outstanding) and one row per payment
(`PAYMENT`, its amount, and which document it settled), merged and sorted by `occurred_at`. Built
entirely from `journal_entry`/`journal_line`/`payment_allocation` via `JdbcTemplate`, matching
`LedgerQueryImpl`'s existing raw-SQL style for this query family.

Exposed as `GET /api/v1/suppliers/{supplierId}/statement?from=&to=` in a small new controller in
`purchasing`, gated by `PurchasingPermission.READ` at organization scope, delegating straight into
the new `accounting` query.

## API surface and error codes

- `POST /api/v1/direct-purchases` request: drop `paymentMethod` entirely.
- `POST /api/v1/supplier-payments` request: add required `paidDocumentType`
  (`SUPPLIER_INVOICE`|`DIRECT_PURCHASE`), `paidDocumentId` (UUID).
- New: `GET /api/v1/suppliers/{supplierId}/statement?from=&to=`.
- `SupplierInvoiceResponse`/`DirectPurchaseResponse`: add `paymentStatus`, `amountOutstanding`.
- `SupplierPaymentResponse`: add `paidDocumentType`, `paidDocumentId`.

| Code | Module | Problem | Meaning |
|---|---|---|---|
| `PURCHASING.PAID_DOCUMENT_NOT_FOUND` | purchasing | NOT_FOUND | `paidDocumentId` doesn't resolve to a real AP-generating document for this supplier/org — same code whether foreign or fake (rule 16) |
| `ACCOUNTING.ALLOCATION_EXCEEDS_REMAINING_BALANCE` | accounting | CONFLICT | payment amount exceeds the targeted invoice's remaining balance |
| `ACCOUNTING.ENTRY_HAS_ALLOCATIONS` | accounting | CONFLICT | reversing an entry `payment_allocation` already references |

## Every file by path

**New:**
- `accounting/api/command/PaymentAllocationService.java`
- `accounting/api/view/AllocationView.java`, `SupplierStatementLine.java`
- `accounting/internal/service/AllocationServiceImpl.java`
- `accounting/internal/domain/PaymentAllocation.java` (append-only entity)
- `accounting/internal/persistence/PaymentAllocationRepository.java`
- `purchasing/api/type/PaymentStatus.java`, `PaidDocumentType.java`
- `purchasing/internal/web/SupplierStatementController.java`

**Edited:**
- `core/src/main/resources/db/migration/V13__purchasing.sql`
- `accounting/api/query/SupplierExposureQuery.java`, `LedgerQuery.java`
- `accounting/internal/service/LedgerQueryImpl.java`, `PostingServiceImpl.java`
- `accounting/internal/persistence/JournalEntryRepository.java`
- `accounting/internal/error/AccountingError.java`
- `purchasing/internal/domain/DirectPurchase.java`
- `purchasing/internal/service/DirectPurchaseService.java`, `SupplierPaymentService.java`
- `purchasing/internal/service/command/RecordDirectPurchaseCommand.java`,
  `RecordSupplierPaymentCommand.java`
- `purchasing/internal/web/request/RecordDirectPurchaseRequest.java`,
  `RecordSupplierPaymentRequest.java`
- `purchasing/internal/web/response/SupplierInvoiceResponse.java`, `DirectPurchaseResponse.java`,
  `SupplierPaymentResponse.java`
- `purchasing/internal/error/PurchasingError.java`
- `docs/core/api/error-catalog.md`, `docs/core/api/permission-catalog.md`

## Tests, and which of the nine they touch

- **Test 4 (concurrency):** two concurrent `SupplierPayment`s both targeting the *same* invoice for
  amounts that individually fit but together exceed its balance — exactly one succeeds, the other
  gets `ALLOCATION_EXCEEDS_REMAINING_BALANCE`, never both accepted.
- **Test 5 (idempotency):** replaying a `SupplierPayment` key creates no second payment and no
  second `payment_allocation` row.
- **Test 7 (immutability):** `payment_allocation` rejects UPDATE/DELETE.
- Unit: `DirectPurchase` no longer accepts a payment method; a payment exactly matching an invoice's
  remaining balance succeeds and marks it `PAID`; a payment for 1 more than the remaining balance is
  rejected and nothing is written.
- Integration: the human's own scenario — `DirectPurchase` for 10,000 (unpaid), a `SupplierPayment`
  of 7,000 against it the same day (`PARTIALLY_PAID`, 3,000 outstanding), a second `SupplierPayment`
  of 3,000 against the *same* `DirectPurchase` the next day (`PAID`). A second, separate
  `DirectPurchase` paid in one shot. `statementFor` over both days shows all events in order with
  correct running paid/outstanding. Reversing any of the four once payments exist against it is
  refused.
- Trial balance (test 3) still zero after the full mixed cycle.

## How the human verifies it by hand

```bash
curl -X POST .../direct-purchases -H "Idempotency-Key: $(uuidgen)" -d \
  '{"organizationId":"...","branchId":"...","warehouseId":"...","supplierId":"'$FARMER'",
    "occurredAt":"2026-09-20T09:00:00Z",
    "lines":[{"productId":"'$MILK'","uomId":"...","quantity":160,"unitCost":62.5}]}'
# -> id = $DP1, amountOutstanding = 10000, paymentStatus = UNPAID

curl -X POST .../supplier-payments -H "Idempotency-Key: $(uuidgen)" -d \
  '{"organizationId":"...","branchId":"...","supplierId":"'$FARMER'","amount":7000,
    "paymentMethod":"CASH","occurredAt":"2026-09-20T18:00:00Z",
    "paidDocumentType":"DIRECT_PURCHASE","paidDocumentId":"'$DP1'"}'
# -> GET /direct-purchases/$DP1: amountOutstanding = 3000, paymentStatus = PARTIALLY_PAID

curl -X POST .../supplier-payments -H "Idempotency-Key: $(uuidgen)" -d \
  '{"organizationId":"...","branchId":"...","supplierId":"'$FARMER'","amount":3000,
    "paymentMethod":"CASH","occurredAt":"2026-09-21T09:00:00Z",
    "paidDocumentType":"DIRECT_PURCHASE","paidDocumentId":"'$DP1'"}'
# -> GET /direct-purchases/$DP1: amountOutstanding = 0, paymentStatus = PAID
# repeating with any amount > 0 now -> 409 ACCOUNTING.ALLOCATION_EXCEEDS_REMAINING_BALANCE

curl .../suppliers/$FARMER/statement?from=2026-09-20&to=2026-09-21
# -> both purchases and both payments, dated, with running paid/outstanding per purchase
```

## Open questions

- Whether `PurchasingPermission.READ` is sufficient for the statement endpoint, or whether exposing
  a supplier's full payment history warrants its own permission. Shipping with `READ` (matches every
  other read in this module); revisit if that proves too broad.
- `statementFor`'s `from`/`to` are optional bounds; shipping with unbounded-both-null allowed.
  Revisit if a very long-lived supplier relationship makes that a real cost.
