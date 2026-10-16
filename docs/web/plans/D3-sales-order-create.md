# Plan D3 — Sales: create a sales order, price its lines, confirm

> **G3 note (2026-10-16):** the branch / warehouse / stock-point vocabulary and the branch-or-warehouse permission scopes on this page describe the model **before** core plans 25–28. The app now speaks **locations, org units and scoped access** — see `plans/G3-locations-and-scoped-access.md` and `architecture/auth-and-permissions.md`. This page is kept as history; do not follow its place or permission wording.

Status: **BUILT 2026-10-10 (awaiting hand check)** — approved by the owner's "continue" after D2 (2026-10-10)**. Closes W-062 (audit P-18). Same UX principles as D1/D2.
Out of scope: deliveries, sales invoices, customer receipts, quick sale (W-063…W-066, next plans), editing lines after creation (no endpoint).

## The flow

```
Sales orders ─[New sales order]→ form (customer, warehouse, lines with suggested prices) → Save draft → Order page
   ─[Set price]→ per unpriced line (dialog) ─[Confirm order]→ credit check + stock reservation → Confirmed
```

## Scope

- **New sales order** button on the list (needs `SALES.SELL` at some warehouse) → `/sales/orders/new`: customer by type-ahead (active customers),
  warehouse (only those the user may sell from; preselected when one), branch, order date/time in the organization's clock, memo; lines:
  product by type-ahead, quantity, **unit price pre-filled from `GET /sales-prices/suggest`** (the customer's own price, else the catalog price — shown
  as "Customer price" / "List price"; "No price set — enter one" when none; typing a price always wins), exact live line and order totals; remove/add line.
  Re-suggests when the customer changes, for lines whose price the user has not typed. Saved as a DRAFT with the prices shown.
- **Order page**: draft banner; lines without a price are called out and **Confirm** explains what is missing; **Set price** per DRAFT line
  (`PUT …/lines/{id}/price`, idempotent) for users who may sell from the warehouse; Confirm/Cancel/Close as built in Slice A.
- Customer options loader (customer area), `canSellAnywhere` policy, sales references loader.

## Backend contract (verified in `core/`)

`POST /api/v1/sales-orders` (Idempotency-Key required): `organizationId, branchId, warehouseId, customerId, occurredAt, memo?, lines[{productId, uomId, quantity, unitPrice?}]`
(no price sent → the customer's price in force, else the catalog's — `SalesOrderService.doCreate`); `SALES.SELL` @ the warehouse; refusals `CUSTOMER_INACTIVE`,
warehouse/branch inactive, `PRODUCT.PRICE_NOT_FOUND`. `PUT /api/v1/sales-orders/{id}/lines/{lineId}/price` (Idempotency-Key required) `{unitPrice}`, `SALES.SELL` @ the order's
warehouse, DRAFT only. `GET /api/v1/sales-prices/suggest?organizationId&customerId&productId&uomId` → `{unitPrice, source}`. Confirm: `PRICE_REQUIRED` if a line is unpriced,
`CREDIT_LIMIT_EXCEEDED`, `INVENTORY.INSUFFICIENT_STOCK` (shown in the dialog, order stays a draft).

## Files

`customer/customers/loaders.ts` (`loadCustomerOptions`) · `sales/orders/`: `policies.ts` (`canSellAnywhere`) · `commands.ts` (`unpricedLines`) · `schemas.ts` (form, totals, request) · `queries.ts`
(`fetchPriceSuggestion`) · `mutations.ts` (`usePriceSalesOrderLine`; create takes the request body) · `loaders.ts` (`loadSalesOrderReferences`) · `components/order-form.client.tsx` ·
`components/price-line-button.client.tsx` · `components/order-detail.tsx` · route `sales/orders/new/page.tsx` · list button. e2e: extend `sales-orders.spec.ts`.

## Tests

Unit: form schema (quantity > 0, price empty or ≥ 0 at 4 decimals, ≥ 1 line), exact totals ignoring unpriced lines, request body (base unit of the product, price omitted when empty, zone instant),
`unpricedLines`. Component: form (suggestion fills the price and names its source, a typed price is not overwritten when the customer changes, "no price" hint, request body, refusal on the field),
price-line dialog (PUT with key, refusal shown). e2e: create the order through the form with a catalog price suggested → order page → set a price on an unpriced line → Confirm refused for no stock
(Slice A regression) → cancel.

## Manual check

1. *Sales → Sales orders → New sales order*: type a customer, add a product — the price appears with "Customer price" or "List price"; change quantity, watch the total; *Save draft*.
2. On the order page, a line without a price says so; *Set price*; then *Confirm order*.
