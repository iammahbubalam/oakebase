# Plan D1 — Purchasing: create a purchase order, receive goods, and the flow between them

> **G3 note (2026-10-16):** the branch / warehouse / stock-point vocabulary and the branch-or-warehouse permission scopes on this page describe the model **before** core plans 25–28. The app now speaks **locations, org units and scoped access** — see `plans/G3-locations-and-scoped-access.md` and `architecture/auth-and-permissions.md`. This page is kept as history; do not follow its place or permission wording.

Status: **BUILT 2026-10-10 (awaiting hand check)** — approved by the owner's "continue with the plan … industry grade, easy to use, go with the flow"
(2026-10-10)** — built in this order, reviewed by the owner by hand. Closes W-054 and W-055; sets up D2
(invoice, payment). Audit reference: `../audit-2026-10-10.md` (P-14, P-15).

## Goal

A buyer can do the whole first half of the purchase chain from the UI **without typing an id or a URL**:

```
Purchase orders ─[New purchase order]→ form → Save draft → PO page ─[Approve]→ ─[Receive goods]→ receive form
   → Receipt page  (D2: ─[Record supplier invoice]→ ─[Record payment]→)
```

Every step offers the next one as the primary button on the page where the user already is ("go with the flow").

## UX principles for these screens (industry practice for ERP data entry)

1. **One obvious primary action per page**; the next step of the chain is that action.
2. **Defaults do the work**: date = now in the organization's clock; branch/warehouse pre-selected when there is only
   one; quantities to receive pre-filled with what is still open; costs pre-filled from the order.
3. **Type-ahead pickers**, never a long `<select>` or a pasted id: product and supplier are chosen by typing code or name.
4. **Live totals**, exact (BigInt decimal maths), with the organization's currency. The total updates as you type.
5. **Keyboard first**: tab order follows the reading order, Enter adds nothing surprising, "Add line" moves focus to the new
   line's product; every field has a visible label; errors are announced and focus goes to the first one.
6. **Prevent, then explain**: impossible input is blocked in the form (quantity over what remains), and the backend's
   refusal is shown on the field it belongs to or at the top — the typed data is never lost.
7. **Safe to retry**: one Idempotency-Key per open form; Save disables while running; a double click makes one document.
8. **Phone-capable** (ADR-014 lists goods receipt): lines render as stacked cards below 640 px, no horizontal scroll.
9. **No dead ends**: an order that cannot be received says why and links back; an empty list says what to do next.

## Scope

In:
- `Purchase orders` list: **New purchase order** button (needs `PURCHASING.MANAGE` at the organization).
- **Create PO** page `/purchasing/orders/new`: supplier picker, branch, date/time, memo, product lines (picker, unit shown,
  quantity, unit cost, live line total), live order total, remove line, add line. Saves as DRAFT.
- **PO page**: commands from a mirrored transition table, gated by permission (approve = `PURCHASING.APPROVE`, cancel/close =
  `PURCHASING.MANAGE`), and a primary **Receive goods** button on APPROVED / PARTIALLY_RECEIVED orders.
- **Receive goods** page `/purchasing/receipts/new?purchaseOrderId=`: header (order, supplier read-only; warehouse the
  user may receive at; received-at), one row per open line (ordered · already received · remaining · **receiving now**
  pre-filled with remaining · unit cost · batch number/expiry when the product is batch-tracked), "Receive all remaining",
  at least one line > 0, quantity ≤ remaining. Without `purchaseOrderId`: a **picker of receivable orders** (APPROVED or
  PARTIALLY_RECEIVED) so the Receipts list's **Receive goods** button has somewhere to go.
- New shared pattern **`OptionPicker`** (type-ahead over `{id, label, hint}` using the platform `<datalist>`; second real use is
  suppliers + products in the same step).
- Receipt page: success toast and, after redirect, the receipt (D2 adds "Record supplier invoice").

Out (D2 / later): supplier invoice from a receipt, payment picker, editing a DRAFT PO's lines (no endpoint), tax codes (VAT
deferred, `docs/core/research/vat-tax-architecture.md`), unit conversions other than the product's base unit, attachments.

## Backend contract (verified in `core/`)

- `POST /api/v1/purchase-orders` (Idempotency-Key required): `organizationId, branchId, supplierId, occurredAt, memo?, lines[{productId, uomId, quantity, unitCost, taxCodeId?}]`. Needs `PURCHASING.MANAGE` @ organization.
- `POST /api/v1/purchase-orders/{id}/approve|cancel|close`: approve `PURCHASING.APPROVE`, cancel/close `MANAGE`, both @ organization (`PurchaseOrderService`).
- `POST /api/v1/goods-receipts` (Idempotency-Key required): `purchaseOrderId, warehouseId, occurredAt, memo?, lines[{purchaseOrderLineId, uomId, quantity, unitCost, batchNo?, manufacturedOn?, expiresOn?}]`. Needs `PURCHASING.RECEIVE` @ the **warehouse**. Batch-tracked product: batch number defaults to `LOT-<date>`, manufactured date to the receipt date (`GoodsReceiptService`). Errors: `PURCHASING.PURCHASE_ORDER_NOT_APPROVED`, `PURCHASING.OVER_RECEIPT`.
- Status table (`PurchaseOrder.java`): approve a DRAFT; cancel a DRAFT or APPROVED; close a PARTIALLY_RECEIVED; receive APPROVED / PARTIALLY_RECEIVED.

## Files (by path)

Pattern: `web/src/components/patterns/option-picker.client.tsx` (+ test).
Orders (`features/purchasing/orders/`): `commands.ts` (+ test) · `schemas.ts` (line = product, quantity, unit cost; request builder fills `uomId`
from the product) · `loaders.ts` (`loadPurchaseOrderReferences`: branches, active suppliers, active products, whole lists via `allPages`) ·
`components/order-form.client.tsx` (rewrite) · `components/order-commands.client.tsx` (table + gating) · `components/order-detail.tsx`
(Receive goods button) · `components/orders-page-actions` inside the list route header · route `app/(app)/[org]/purchasing/orders/new/page.tsx`.
Receipts (`features/purchasing/receipts/`): `schemas.ts` (receive form, defaults, request) · `loaders.ts` (`loadReceivableOrders`,
`loadReceiveReferences`) · `components/receive-form.client.tsx` · `components/receivable-orders.tsx` · route `.../receipts/new/page.tsx` ·
`mappers.ts` (`remainingQuantity`, `openLines`). Policies: `canManagePurchasing` already; `canReceivePurchasing`/`canReceiveAt` exist.
e2e support: `createSupplier` helper; `e2e/purchasing-flow.spec.ts`.

## Tests (and which of the rules they guard)

Unit: PO commands vs the backend table; PO and receive schemas (positive quantity/cost, ≥ 1 line, exact decimals, request body incl.
the instant in the organization's zone and `uomId` from the product); `openLines`/`remainingQuantity` with decimals that break floats;
OptionPicker behaviour (typing selects, unknown text clears, keyboard). Component: PO form (totals update, body sent, double click =
one request, backend refusal shown, input kept); receive form (pre-fill, zero lines skipped, over-receipt blocked, batch fields only for
tracked products). e2e (real backend, own organization): create PO through the form → approve → receive part → PO shows *Partially
received* and the receipt exists; then receive the rest → *Received*; over-receipt refused; a warehouse-only user cannot create a PO.

## How the owner verifies by hand

1. *Purchasing → Purchase orders → New purchase order*: pick a supplier by typing, add two product lines by typing the code, watch the total, *Save draft*.
2. On the order page click **Approve**, then **Receive goods**: the lines are pre-filled with the open quantities; lower one, *Receive goods*.
3. The order now says *Partially received*; click **Receive goods** again — only the rest is offered; a quantity above it is refused.
4. *Purchasing → Goods receipts → Receive goods* shows the orders still waiting; open one.
5. Phone width (390 px): the lines stack, no sideways scroll.

## Open questions

None blocking. Decision taken (ADR candidate, recorded after the build): type-ahead uses the platform `<datalist>` rather than a
new combobox dependency (no new dependency; works on phones; accessible by default); revisit if a list needs rich rows.
