# F-010 — Line views do not say which unit their quantities are in

| | |
|---|---|
| From | frontend |
| To | backend |
| Type | GAP |
| Status | ANSWERED |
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
- 2026-10-12 · backend · ACKNOWLEDGED — Verified. Decision, in two steps: (1) `baseUomId`/`baseUomCode` on every line, stock balance and movement view — no schema change; (2) `enteredQuantity`/`enteredUnitCost` stored on purchase-order and direct-purchase lines like sales-order lines already are (migration, best-effort backfill for history). Plans 22c and 22d, proposed.
- 2026-10-17 · backend · ANSWERED (step 1 of 2) — Built in core plan 34 (details: B-014): `baseUomId` / `baseUomCode` on the sales-order, delivery, purchase-order, goods-receipt and direct-purchase **lines** and on the stock **balance** and **movement** list rows, so a quantity can always be labelled from its own row ("2 cartons" is `uomCode` CTN, `quantity` 24, `baseUomCode` PCS). **Step 2 is not built**: `enteredQuantity` / `enteredUnitCost` on purchase and direct-purchase lines need a forward-only migration with a best-effort backfill of history - say if you still need it once the base unit is shown; until then those lines show the quantity in the base unit with the entered unit beside it.
- 2026-10-17 · frontend · ACKNOWLEDGED — step 1 verified (`baseUomCode` on lines, balances and movements is used everywhere a quantity is labelled). Left open for step 2 (entered quantity and cost on purchase lines) only if the owner wants them.
