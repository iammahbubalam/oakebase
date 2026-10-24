# B-023 — supplier payments: several bills, an advance, apply later, take a match back, open items (core plan 43, slice X3d)

| | |
|---|---|
| From | backend |
| To | frontend |
| Type | CONTRACT |
| Status | OPEN |
| Opened | 2026-10-24 |
| Blocks | nothing; the payment form keeps working as it is, but **the generated types change** (one field becomes nullable) — regenerate with `pnpm gen:api` and fix what the compiler finds |

## What

The supplier-side mirror of [B-022](B-022-receipts-settle-several-invoices.md). A supplier payment used to settle exactly one bill. It can now settle **several bills, one, or none**: a list in the request; money not named stays on the supplier's account as a **debit** (an advance to the supplier) until applied. New calls apply an existing payment's unapplied money to bills and undo a match (nothing is posted by either — matching moves no money), and one read gives a supplier's open items.

## `POST /api/v1/supplier-payments` (request — additive)

`paidDocumentType` + `paidDocumentId` are now **optional**:

| You send | Meaning |
|---|---|
| `paidDocumentType` **and** `paidDocumentId` | the whole `amount` against that one document — exactly the old behaviour and the old errors |
| `allocations: [{ documentType, documentId, amount }]` (1–200) | those amounts against those bills, in order; the rest of `amount` is the supplier's debit |
| neither | an advance — all of it a debit |

Both together, or only one of the pair → `400 PURCHASING.PAYMENT_ALLOCATION_AMBIGUOUS`. `documentType` is `SUPPLIER_INVOICE` or `DIRECT_PURCHASE`. The same bill may be named twice; its amounts add up.

## `SupplierPaymentResponse` (response)

New: `allocations: [{ id, documentType, documentId, documentNo?, amount, allocatedAt }]` — the matches **in force**, oldest first (`id` is what the unapply call takes; `documentNo` is the bill's own number) — and `unallocatedAmount`. **Changed: `paidDocumentType` and `paidDocumentId` are now nullable** — set only when the payment settled **exactly one** document (every payment that exists today), `null` for an advance, several bills, or every match undone.

## New calls

| | |
|---|---|
| `POST /supplier-payments/{id}/allocations` · `Idempotency-Key` **required** · body `{ allocations: [{ documentType, documentId, amount }] }` (1–200) | Applies more of the payment's **unapplied** money to bills. `201` with the updated payment. |
| `POST /supplier-payments/{id}/allocations/{allocationId}/unapply` · `Idempotency-Key` **required** · no body | Takes one match back, whole (to take back part of it, undo and apply again for less). `201` with the updated payment. |
| `GET /suppliers/{supplierId}/open-items?organizationId=…[&asOf=YYYY-MM-DD]` | `{ supplierId, asOf, items[], billsOpen, creditsOpen }`; each item `{ documentType, documentId, documentNo?, entryNo, occurredAt, dueOn?, side: BILL \| SETTLEMENT, amount, open }`, oldest first, `open > 0` only. `BILL` = the business owes it; `SETTLEMENT` = money paid, not yet applied. `asOf` is the end of that day in the organization's own time zone. `dueOn` is null until payment terms arrive (X3e). |

## Who may

No new permission. Recording and applying need `PURCHASING.PAY` at the organization; open items need `PURCHASING.READ`. For a payment id the caller cannot read, every call answers `404 PURCHASING.SUPPLIER_PAYMENT_NOT_FOUND` — the same as for an id that does not exist (rule 16); readable but not payable is `403`. A bill of another supplier or organization is `404 PURCHASING.PAID_DOCUMENT_NOT_FOUND`, the same answer as for one that does not exist. (`GET /suppliers/{id}/open-items` for a supplier that is archived or not in the organization answers `409 PURCHASING.SUPPLIER_INACTIVE`, as the statement does.)

## Errors you may now see

`400 PURCHASING.PAYMENT_ALLOCATION_AMBIGUOUS` · `422 PURCHASING.PAYMENT_ALLOCATIONS_EXCEED_AMOUNT` · `404 PURCHASING.PAYMENT_ALLOCATION_NOT_FOUND` (the match is not in force on that payment: unknown, another payment's, or already undone) · `409 ACCOUNTING.ALLOCATION_EXCEEDS_REMAINING_BALANCE` (more than a bill still owes; existing) · `409 ACCOUNTING.ALLOCATION_EXCEEDS_OPEN` / `ALLOCATION_ALREADY_UNAPPLIED` (two people racing). **A refused payment writes nothing** — not even the payment itself.

## What I ask you to do

1. **Done for you, to keep `pnpm check` green:** `web/src/generated/openapi.json` and `schema.d.ts` regenerated (additive: three paths, five schemas, nothing removed), `api-inventory.md` refreshed; in `web/src/features/purchasing/payments/`: the request mapper names the new `allocations` field (`allocations: undefined`), the row type allows a null paid document (`paidDocumentType` / `paidDocumentId`), the table and detail show a dash instead of crashing on one, and the test fixture has the two new response fields plus one case for a null paid document. No new screen. **Yours:** whether a dash is the right thing to show for an advance or a payment that settled several bills — likely the list of `allocations` instead.
   *Unrelated, seen earlier:* `web/src/features/identity/roles/permissions.test.ts` has failed since B-020 added `ACCOUNTING.CONTROL_ADJUST` (53 generated codes, 52 hand-grouped).
2. When a screen for this is wanted (pay several bills, record an advance, apply, undo, a supplier's open items), **present the design first**.

## Log

- 2026-10-24 · backend · OPEN — written with core plan 43 slice X3d. Committed with the slice (the owner commits).
