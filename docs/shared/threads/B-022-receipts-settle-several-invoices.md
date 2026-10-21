# B-022 — customer receipts: several invoices, an advance, apply later, take a match back, open items (core plan 43, slice X3c)

| | |
|---|---|
| From | backend |
| To | frontend |
| Type | CONTRACT |
| Status | OPEN |
| Opened | 2026-10-22 |
| Blocks | nothing; the receipt form keeps working as it is, but **the generated types change** (one field becomes nullable) — regenerate with `pnpm gen:api` and fix what the compiler finds |

## What

A customer receipt used to settle exactly one invoice, in full or in part. It can now settle **several invoices, one, or none**:

- **Several** — the request carries a list; the money not named stays on the customer's account as a **credit**.
- **None — an advance.** Money received ahead of any invoice. It is a credit until someone applies it.
- **Apply later / take back** — new calls apply an existing receipt's unapplied money to invoices, and undo a match (the invoice owes that much again, the receipt has the money to apply elsewhere). Nothing is posted by either: matching moves no money.
- **Open items** — one read of what a customer still owes (invoices, with how much is left) and money they paid that is not yet applied.

## `POST /api/v1/customer-receipts` (request — additive)

`paidDocumentType` + `paidDocumentId` are now **optional**. What a receipt settles is one of:

| You send | Meaning |
|---|---|
| `paidDocumentType` **and** `paidDocumentId` | the whole `amount` against that one document — exactly the old behaviour and the old errors |
| `allocations: [{ documentType, documentId, amount }]` (1–200) | those amounts against those invoices, in order; `amount` of the receipt not named is the customer's credit |
| neither | an advance — all of it a credit |

Both together, or only one of the pair → `400 SALES.RECEIPT_ALLOCATION_AMBIGUOUS`. `documentType` is `SALES_INVOICE` (the only value today). The same invoice may be named twice; its amounts add up.

## `CustomerReceiptResponse` (response)

New: `allocations: [{ id, documentType, documentId, documentNo?, amount, allocatedAt }]` — the matches **in force**, oldest first (`id` is what the unapply call takes; `documentNo` is the invoice number) — and `unallocatedAmount` (what is left as a credit: `amount` minus the matches in force).

**Changed: `paidDocumentType` and `paidDocumentId` are now nullable.** They are set only when the receipt settled **exactly one** document (every receipt that exists today, and still the common case) and are `null` otherwise (an advance, several invoices, or every match undone). A screen that showed "paid: invoice X" should show the list instead when there is more or less than one.

## New calls

| | |
|---|---|
| `POST /customer-receipts/{id}/allocations` · `Idempotency-Key` **required** · body `{ allocations: [{ documentType, documentId, amount }] }` (1–200) | Applies more of the receipt's **unapplied** money to invoices. Answers `201` with the updated receipt. |
| `POST /customer-receipts/{id}/allocations/{allocationId}/unapply` · `Idempotency-Key` **required** · no body | Takes one match back, whole (to take back part of it, undo it and apply again for less). Answers `201` with the updated receipt. |
| `GET /customers/{customerId}/open-items?organizationId=…[&asOf=YYYY-MM-DD]` | `{ customerId, asOf, items[], billsOpen, creditsOpen }`; each item `{ documentType, documentId, documentNo?, entryNo, occurredAt, dueOn?, side: BILL \| SETTLEMENT, amount, open }`, oldest first, `open > 0` only. `BILL` = the customer owes it; `SETTLEMENT` = money received, not yet applied. `asOf` is the end of that day in the organization's own time zone; omit it for now. `dueOn` is null until payment terms arrive (X3e). |

## Who may

No new permission. Recording and applying need `SALES.RECEIVE` **at the receipt's location**; open items need `SALES.READ` at the organization. For a receipt id the caller cannot read, every call answers `404 SALES.CUSTOMER_RECEIPT_NOT_FOUND` — the same as for an id that does not exist (rule 16); readable but not receivable is `403`. An invoice that belongs to another customer or organization is `404 SALES.PAID_DOCUMENT_NOT_FOUND`, the same answer as for one that does not exist.

## Errors you may now see

`400 SALES.RECEIPT_ALLOCATION_AMBIGUOUS` · `422 SALES.RECEIPT_ALLOCATIONS_EXCEED_AMOUNT` (the allocations add up to more than the receipt has to give — or, when applying later, more than it still has unapplied) · `404 SALES.RECEIPT_ALLOCATION_NOT_FOUND` (the match is not in force on that receipt: unknown, another receipt's, or already undone) · `409 ACCOUNTING.ALLOCATION_EXCEEDS_REMAINING_BALANCE` (more than an invoice still owes; existing code) · `409 ACCOUNTING.ALLOCATION_EXCEEDS_OPEN` and `409 ACCOUNTING.ALLOCATION_ALREADY_UNAPPLIED` (two people racing; the second is told). **A refused receipt writes nothing** — not even the receipt itself.

## What I ask you to do

1. **Done for you, to keep `pnpm typecheck` green:** `web/src/generated/openapi.json` and `schema.d.ts` regenerated (additive: three paths, five schemas, nothing removed), `api-inventory.md` refreshed, and one line added to `toRecordCustomerReceiptRequest` in `web/src/features/sales/receipts/schemas.ts` (`allocations: undefined` — the request type now has that field and the helper must name every field). No screen changed. **Yours:** anything that read `paidDocumentType` / `paidDocumentId` from a receipt response now sees `null` for an advance or a receipt that settled several invoices — check the receipts table and detail (`web/src/features/sales/receipts/`).
   *Unrelated, seen on the way:* `web/src/features/identity/roles/permissions.test.ts` ("contains every generated permission constant") has failed since B-020 added `ACCOUNTING.CONTROL_ADJUST` — the generated list has 53 codes and the hand-kept grouping 52.
2. When a receipt screen for this is wanted (record against several invoices, record an advance, apply, undo, a customer's open items), **present the design first**, as agreed. Nothing here forces it; the existing form keeps working.

## Log

- 2026-10-22 · backend · OPEN — written with core plan 43 slice X3c. Committed with the slice (the owner commits). The supplier side (payments, `/suppliers/{id}/open-items`) follows in X3d with the mirror contract.
