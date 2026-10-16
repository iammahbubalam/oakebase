# Plan D4 — Sales: deliver goods against a confirmed order (deliveries list, detail, reversal)

> **G3 note (2026-10-16):** the branch / warehouse / stock-point vocabulary and the branch-or-warehouse permission scopes on this page describe the model **before** core plans 25–28. The app now speaks **locations, org units and scoped access** — see `plans/G3-locations-and-scoped-access.md` and `architecture/auth-and-permissions.md`. This page is kept as history; do not follow its place or permission wording.

Status: **BUILT 2026-10-11 (awaiting hand check)** — approved by the owner's "continue" after D3 (2026-10-10)**. Closes W-063 and W-070 (deliveries part); adds the **Sales** hub so the
menu opens something other than one list. Next plans: D5 sales invoice (W-064) and customer receipt (W-065). Same UX principles as D1–D3.

## Flow

```
Sales order (Confirmed / Partially delivered) ─[Deliver goods]→ form (pre-filled with what is still open) → Delivery page
   Delivery page: ─[Reverse]→ (asks the business date) · (D5: ─[Record sales invoice]→)
Deliveries list ─[Deliver goods]→ choose a confirmed order → form          Sales hub (/sales): cards for Sales orders, Deliveries
```

## Scope

- **Deliver goods** `/sales/deliveries/new?salesOrderId=`: customer, order and warehouse shown read-only; delivered-on (now, organization clock), memo; one row per
  order line with something still open: product, ordered · delivered · open, **delivering now** pre-filled with what is open; "Deliver everything open" / "Clear";
  a row cannot take more than is open (`SALES.OVER_DELIVERY` also shown); at least one row; the value delivered (quantity × the order's price) shown exact.
  Stock was reserved when the order was confirmed, so no batch or warehouse is chosen here. Without `salesOrderId`: a picker of deliverable orders (CONFIRMED / PARTIALLY_DELIVERED).
- **Deliveries list** (filters parsed from the URL: warehouse, customer, order, dates; filter controls come with the list-filter slice), **delivery page** (lines with batch,
  link to the order), **Reverse** with its own business date (needs `SALES.SELL` at the delivery's warehouse; a delivery that is already invoiced is refused with
  `SALES.DELIVERY_ALREADY_INVOICED` and the message is shown).
- Order page: **Deliver goods** primary button while deliverable and the user may sell from the warehouse; link to the order's deliveries.
- **Sales hub** `/sales` (cards the user may open); the menu entry now opens it.

Out: invoices and receipts (D5), delivery cost display (the response carries the moving-average cost; it is not shown to sales staff), partial reversal of a line, delivery to a different warehouse than the order's.

## Backend contract (verified in `core/` and the generated types)

`POST /api/v1/deliveries` (Idempotency-Key required): `salesOrderId, occurredAt, memo?, lines[{salesOrderLineId, quantity}]`; `SALES.SELL` at the order's warehouse and `SALES.READ`
there (else 404, rule 16); consumes the order's reservations. Refusals: `OVER_DELIVERY`, `SALES_ORDER_NOT_CONFIRMED`, `DELIVERY_RESERVATION_INSUFFICIENT`.
`POST /api/v1/deliveries/{id}/reverse` `{occurredAt}` (Idempotency-Key required). `GET /api/v1/deliveries` (filters: branch, warehouse, customer, salesOrder, from, to; cursor),
`GET /api/v1/deliveries/{id}`. A delivery response carries `salesOrderId`, `warehouseId`, `reversalOfId`, lines `{id, salesOrderLineId, productCode, productName, uomCode, batchId, quantity, unitCost}`.

## Files

`features/sales/deliveries/`: `keys.ts` · `mappers.ts` (+ test: `remainingToDeliver`, `toDeliverableLines`) · `schemas.ts` (filters, form, request) · `queries.ts` · `loaders.ts` ·
`mutations.ts` · `components/{deliveries-table.client,delivery-detail,reverse-delivery-button.client,deliver-form.client,deliverable-orders}.tsx` · routes `sales/deliveries/{page,[id]/page,new/page}.tsx` ·
`sales/page.tsx` (hub) · `sales/manifest.ts` · order page button · `orders/commands.ts` (`canDeliverStatus`). e2e: extend `sales-orders.spec.ts` (needs stock: receive through a purchase order via the API helpers).

## Tests

Unit: remaining quantity exactness, deliverable lines, schema (per-row maximum, ≥ 1 row, request body, zone instant), status table. Component: deliver form (pre-fill, short delivery, over-delivery blocked, request body,
backend refusal kept on screen), reverse button. e2e: stock arrives → order created and confirmed → Deliver goods from the order page (partial) → order *Partially delivered* → deliver the rest from the Deliveries list → *Delivered* → reverse one delivery → order back to *Partially delivered*.

## Manual check

1. Open a confirmed order → **Deliver goods** → lower one quantity → *Deliver goods* → the order says *Partially delivered*.
2. *Sales → Deliveries → Deliver goods* → choose the order → deliver the rest → *Delivered*.
3. Open a delivery → **Reverse** → pick the date → the order goes back to *Partially delivered*.
