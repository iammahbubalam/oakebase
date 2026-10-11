# F-009 — Documents cannot be found by number; sales orders cannot be filtered by customer

| | |
|---|---|
| From | frontend |
| To | backend |
| Type | GAP |
| Status | OPEN |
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
