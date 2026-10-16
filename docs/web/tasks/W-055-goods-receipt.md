# W-055 — Goods receipt against a PO, and its reversal

> **G3 note (2026-10-16):** the branch / warehouse / stock-point vocabulary and the branch-or-warehouse permission scopes on this page describe the model **before** core plans 25–28. The app now speaks **locations, org units and scoped access** — see `plans/G3-locations-and-scoped-access.md` and `architecture/auth-and-permissions.md`. This page is kept as history; do not follow its place or permission wording.

## Status
REVIEW

## System
Feature modules

## Objective
Receive goods into a warehouse against an approved PO; reverse a mistaken receipt.

## Context
Posts stock and GRNI; checked at the receiving warehouse.

## Scope
- receive form from the PO: per line quantity, batch (if tracked), business date
- receipt view
- *Reverse* with business date (confirm dialog)

## Non-goals
- receipts without a PO (that is direct purchase, W-058)

## Depends on
W-054, W-047.

## Backend endpoints
- `POST /api/v1/goods-receipts` → 201 `GoodsReceiptResponse` — PURCHASING.READ, PURCHASING.RECEIVE @ warehouse — `Idempotency-Key` **required**
- `GET /api/v1/goods-receipts/{id}` → 200 `GoodsReceiptResponse` — PURCHASING.READ (filters) @ warehouse
- `POST /api/v1/goods-receipts/{id}/reverse` → 201 `GoodsReceiptResponse` — PURCHASING.RECEIVE @ warehouse — `Idempotency-Key` **required**

## Business rules
`PURCHASING.OVER_RECEIPT`; `…GOODS_RECEIPT_ALREADY_INVOICED` (cannot reverse once billed); `…ALREADY_REVERSED`; `…CANNOT_REVERSE_A_REVERSAL`; a reversal may drop on-hand below reserved (plan 17). `PURCHASING.RECEIVE` at the warehouse.

## Server / client
Pattern *Document with commands* (`ui-ux-patterns.md` §4): server document view; each command is a client button + confirm dialog (W-022).

## Data flow
Door 1 for the document; door 3 for commands via W-013 with an `Idempotency-Key` per intent (required, 428 without). Documents take no `If-Match`: a stale command comes back as a business 409 → reload the document and show the message. Invalidate the document, its list, and linked documents.

## States
loading · empty · error (describe + correlation id + retry) · success · refreshing · no-permission (`ui-ux-patterns.md`).

## Security
Commands shown only when `can(PURCHASING.RECEIVE, receiving warehouse)` passes **and** the status allows them; the backend re-checks both.

## Performance
Within the page-type budget (`performance.md`); loaders in parallel.

## Accessibility
Labels on every input, errors announced, commands reachable by keyboard, dialogs trap focus.

## Files
- add `src/app/(app)/[org]/purchasing/receipts/**`

## Acceptance
- over-receipt → message; reverse → stock goes back; reversing an invoiced receipt → message

## Tests
Component.

## Manual check
Approved PO → *Receive* 60 of 100 → PO shows PARTIALLY_RECEIVED; stock +60. *Reverse* the receipt → stock −60.

## Risks
Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions
none

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
- Mappers: `toGoodsReceiptRow`, `toGoodsReceiptDetail`.
- Cache keys & mutations: `receiptsKeys.all`, `receiptsKeys.detail`, `useCreateGoodsReceipt` (ReceiveGoodsRequest with required `Idempotency-Key`), `useReverseGoodsReceipt` (ReverseGoodsReceiptRequest with required `Idempotency-Key`).
- Loaders & policies: `loadGoodsReceiptDetail`, `canReceivePurchasing`.
- Verification: `pnpm check` and `pnpm build` passing with zero errors.

## Audit 2026-10-10 — status set back to IN_PROGRESS (historical: the gaps below were found then; the slice notes at the end say what was fixed since)
See `../audit-2026-10-10.md` (findings C1–C6, M1–M8). Open gaps for this task:
- Receive-goods form not built (`useCreateGoodsReceipt` unused; no receipts/new route; no link from a PO). Reversal sends `new Date()` and offers no business date. Org-scope-only permission.

## Slice notes since the audit (kept when the file was restored, 2026-10-11)
- **Slice C: reversal checks the receipt's own warehouse.**

## Completion notes (plan D1, 2026-10-10)
Built per plan D1. **Receive goods**: from the order page (primary button once approved) or from the Goods receipts list (picker of orders still waiting) → `/purchasing/receipts/new?purchaseOrderId=`: warehouse (only those the user may receive at; preselected when one), arrived-on, memo, one row per open line pre-filled with exactly what is still open at the order's cost, batch number / manufactured / expiry for batch-tracked products only, "Receive everything open" / "Clear quantities", exact live total, a row cannot take more than what is open (`OVER_RECEIPT` is also shown if the backend refuses). Reversal now asks for its business date. Tests: open-line maths, schema (over-receipt per row, at least one row, request body, batch fields only for tracked products), form component (8), e2e: partial receive → *Partially received* → rest from the list → *Received* → nothing waiting.
