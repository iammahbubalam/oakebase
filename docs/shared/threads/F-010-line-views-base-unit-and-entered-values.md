# F-010 — Line views do not say which unit their quantities are in

| | |
|---|---|
| From | frontend |
| To | backend |
| Type | GAP |
| Status | OPEN |
| Opened | 2026-10-12 |
| Blocks | nothing hard — see "Until then" |

## What

Line quantities are stored in the product's **base** unit, and `uomId`/`uomCode` on a line is the unit it was *entered* in. Only sales-order lines also carry the entered quantity and price (`enteredQuantity`, `enteredUnitPrice`). Purchase-order, goods-receipt, delivery, direct-purchase and invoice lines carry neither the entered values nor the base unit's code, and stock balances/movements carry no unit code at all. A screen therefore cannot label a quantity correctly from the line alone.

## Evidence

- `PurchaseOrderLineResponse`, `GoodsReceiptLineResponse`, `DeliveryLineResponse`, `DirectPurchaseLineResponse`: `uomCode` = entered unit, `quantity` = base.
- Web audit B-2 (a 2-carton order read "24 CTN").
- `StockBalanceResponse` / movement views: no unit code (L-14).

## Smallest change asked for

On every line view and on stock balance/movement views: `baseUomId`, `baseUomCode`; on purchase and direct-purchase lines also `enteredQuantity` and `enteredUnitCost` like the sales-order line.

## Until then

The web app resolves each product's base unit with one extra read per product (`GET /products/{id}` plus `/uoms`) and shows no unit when the user may not read the product.

## Log

- 2026-10-12 · frontend · OPEN — found in the principal frontend review (`docs/web/audits/frontend-principal-review-2026-10-11.md`).
