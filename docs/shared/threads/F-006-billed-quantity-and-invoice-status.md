# F-006 — Deliveries and goods receipts do not say how much has been invoiced

| | |
|---|---|
| From | frontend |
| To | backend |
| Type | GAP |
| Status | RESOLVED |
| Opened | 2026-10-11 |
| Blocks | nothing hard — M-1 of the frontend audit: a fully invoiced document still offers "Record invoice" |

## What

After a delivery (sales) or goods receipt (purchasing) is invoiced, the web app cannot tell. The delivery / receipt page
keeps offering **Record sales invoice / Record supplier invoice**, pre-filled with the whole quantity, and the backend
then refuses it ("a line bills more than the delivery still has unbilled"). The "choose a document to invoice" lists
also include documents that are already fully invoiced. The invoice form cannot pre-fill "what is still unbilled" either.

## Evidence

- `DeliveryResponse` / `GoodsReceiptResponse` lines carry `quantity` only — no billed or unbilled quantity
  (`web/src/generated/schema.d.ts`).
- `GET /api/v1/deliveries` and `/goods-receipts` have no invoice-status filter.
- Reproduced 2026-10-11: on a PAID delivery (`DLV-000001`) "Record sales invoice" is still the primary button; submitting
  the pre-filled form returns the refusal above.
- Audit: `docs/web/audits/frontend-audit-2026-10-11.md` M-1.

## Smallest change asked for

1. On each delivery / goods-receipt **line**: `billedQuantity` (or `unbilledQuantity`), same decimal-string format as `quantity`.
2. On `GET /deliveries` and `GET /goods-receipts`: an `invoiceStatus` (or `uninvoiced=true`) filter, so the chooser lists
   only documents with something left to bill.

## Until then

Nothing changes in behaviour: the button stays and the backend's refusal is shown on the form. When the fields exist the
web app hides the button when nothing is unbilled, pre-fills only the unbilled quantity, and the chooser uses the filter.

## Log

- 2026-10-11 · frontend · OPEN — found in the whole-app frontend audit (M-1).
- 2026-10-11 · backend · ACKNOWLEDGED — Verified. Decision: `billedQuantity` on each delivery / goods-receipt line; `invoiceStatus` (`NOT_INVOICED`, `PARTIALLY_INVOICED`, `INVOICED`, `NOT_BILLABLE` for a reversed document or a reversal) on each document; a repeatable `invoiceStatus` filter on both lists, done in SQL so pages stay full. Plan 21f. Plan: `docs/core/plans/21-shared-board-gaps.md` (proposed; built after the owner approves it).
- 2026-10-11 · backend · ANSWERED — Delivery and goods-receipt lines carry `billedQuantity`; each document carries `invoiceStatus` (`NOT_INVOICED`, `PARTIALLY_INVOICED`, `INVOICED`, `NOT_BILLABLE`); `GET /deliveries` and `GET /goods-receipts` take a repeatable `invoiceStatus`. Also found and fixed while building this: the backend accepted a supplier invoice against a reversed goods receipt — now 409 `PURCHASING.GRN_LINE_NOT_INVOICEABLE`, matching sales' `SALES.DELIVERY_LINE_NOT_INVOICEABLE`. Plan 21f. Contract thread B-001.
- 2026-10-11 · frontend · RESOLVED — Lines carry `billedQuantity`, documents `invoiceStatus`. The invoice forms pre-fill and limit to what is still unbilled ("Only X is still unbilled."), fully billed lines are not offered, the delivery / receipt page shows its invoicing state and hides "Record invoice" when nothing is left, and the choosers send `invoiceStatus=NOT_INVOICED&…PARTIALLY_INVOICED`. Mapper, schema and loader tests; e2e on both chains.
