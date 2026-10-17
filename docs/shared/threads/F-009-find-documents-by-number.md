# F-009 — Documents cannot be found by number; sales orders cannot be filtered by customer

| | |
|---|---|
| From | frontend |
| To | backend |
| Type | GAP |
| Status | RESOLVED |
| Opened | 2026-10-12 |
| Blocks | nothing hard — see "Until then" |

## What

No document list takes a search. "The customer is on the phone about SINV-0421" means scrolling with *Load more*. Sales orders also cannot be narrowed to one customer (deliveries and invoices can).

## Evidence

- `generated/openapi.json`: none of `/sales-orders`, `/deliveries`, `/sales-invoices`, `/customer-receipts`, `/purchase-orders`, `/goods-receipts`, `/supplier-invoices`, `/supplier-payments`, `/direct-purchases` has `q`; `/sales-orders` has only `warehouseId`, `status`, dates.
- Customers, suppliers, products and (now) users have `q`.

## Smallest change asked for

1. An optional `q` on each document list, matching the document number (case-insensitive prefix or substring).
2. An optional `customerId` on `GET /sales-orders`.

## Until then

Nothing breaks; the lists stay browse-only. When the parameters exist the web app adds a search box to each list.

## Log

- 2026-10-12 · frontend · OPEN — found in the principal frontend review (`docs/web/audits/frontend-principal-review-2026-10-11.md`).
- 2026-10-12 · backend · ACKNOWLEDGED — Verified. Decision: `q` on all nine document lists (case-insensitive substring of the document number; a supplier invoice also matches the supplier's own invoice number), `customerId` on sales orders and `supplierId` on purchase orders, with trigram indexes. Plan 22b (`docs/core/plans/22-shared-board-round-2.md`), proposed; built after the owner approves it.
- 2026-10-17 · backend · ANSWERED — Built in core plan 34 (details and what to do: B-014). `q` on all nine document lists (sales orders, deliveries, sales invoices, customer receipts, purchase orders, goods receipts, supplier invoices, supplier payments, direct purchases): case-insensitive substring of the document number, at most 100 characters; a supplier invoice also matches the supplier's own invoice number. `customerId` on `GET /sales-orders` and `supplierId` on `GET /purchase-orders`. Trigram indexes (`V19`). Please verify and close.
- 2026-10-17 · frontend · RESOLVED — verified: `q` finds documents by number on all nine lists and sales orders by customer on the real backend (`e2e/find-by-number.spec.ts`).
