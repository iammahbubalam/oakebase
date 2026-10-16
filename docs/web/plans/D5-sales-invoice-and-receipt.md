# Plan D5 — Sales: invoice a delivery, record the customer's receipt

> **G3 note (2026-10-16):** the branch / warehouse / stock-point vocabulary and the branch-or-warehouse permission scopes on this page describe the model **before** core plans 25–28. The app now speaks **locations, org units and scoped access** — see `plans/G3-locations-and-scoped-access.md` and `architecture/auth-and-permissions.md`. This page is kept as history; do not follow its place or permission wording.

Status: **BUILT 2026-10-11 (awaiting hand check)** — approved by the owner's "continue" after D4 (2026-10-11)**. Closes W-064, W-065 and the invoices/receipts lists of W-070. Completes the order-to-cash chain
(order → deliver → invoice → receipt) the way D2 completed the purchase chain. Same UX principles as D1–D4.

## Flow

```
Delivery page ─[Record sales invoice]→ form (pre-filled from the delivery, prices from the order) → Invoice page
   Invoice page ─[Record receipt]→ form (pre-filled: invoice, customer, amount = what is outstanding) → Receipt page
Invoices list ─[New sales invoice]→ choose a delivery → form        Receipts list ─[Record receipt]→ choose an open invoice → form
```

## Scope

- **Invoice form** `/sales/invoices/new?deliveryId=`: customer and branch from the delivery (read-only); invoiced-on (now, organization clock), memo; one row per delivery line: product,
  delivered quantity, **quantity billed** (pre-filled with the delivered quantity), **unit price** (pre-filled with the order's price, editable), live exact line and invoice totals;
  an empty row is not billed; a reversal delivery cannot be invoiced. Without `deliveryId`: a list of deliveries to choose from (reversals left out; whether one is already billed is the backend's call).
  One delivery per invoice here; consolidating several deliveries into one invoice is a later enhancement (the endpoint supports it).
- **Receipt form** `/sales/receipts/new?invoiceId=`: invoice and customer shown read-only; amount pre-filled with the outstanding balance ("Receive in full"), above 0 and not above what is owed; method,
  reference, received-on, memo. Without `invoiceId`: everything still owed, oldest first.
- Lists: invoices (customer, date, total, outstanding, payment status), receipts (customer, amount, method, date); detail pages; next-step buttons (delivery → invoice, invoice → receipt); hub cards; both money lists and
  actions are **organization-level** (`SALES.READ` at the organization; recording a receipt needs `SALES.RECEIVE`; invoicing also needs `SALES.SELL` at the delivery's warehouse — `SalesInvoiceService`).

Out: reversing an invoice or receipt (corrections are reversing entries — a later task), tax (VAT deferred), consolidating invoices, credit notes, customer statement (W-069), list filter controls.

## Backend contract (verified in `core/` and the generated types)

`POST /api/v1/sales-invoices` (Idempotency-Key required): `organizationId, branchId, customerId, occurredAt, memo?, lines[{deliveryLineId, quantity, unitPrice?}]`; refusals `DELIVERY_LINE_NOT_INVOICEABLE`, `INVOICE_EXCEEDS_DELIVERY`,
`DELIVERY_ALREADY_INVOICED`. `POST /api/v1/customer-receipts` (Idempotency-Key required): `organizationId, branchId, customerId, amount, paymentMethod, reference?, occurredAt, memo?, paidDocumentType: "SALES_INVOICE", paidDocumentId`;
`SALES.RECEIVE` @ organization. Invoice response: `invoiceNo, paymentStatus, amountOutstanding, lines{deliveryLineId, productName, quantity, unitPrice}`. Delivery lines carry `salesOrderLineId`, so prices come from the order.

## Files

`features/sales/invoices/` and `features/sales/receipts/` (keys, mappers, schemas, queries, loaders, mutations, components), routes `sales/invoices/{page,[id],new}` and `sales/receipts/{page,[id],new}`, `orders/policies.ts`
(`canReadSalesFinance`, `canReceiveMoney`), hub cards, delivery page button, e2e `sales-flow.spec.ts` (order → deliver → invoice → receipt in two parts → *Paid*).

## Tests

Unit: invoice schema (≤ delivered, ≥ 1 row, price format, request incl. explicit price), receipt schema (0/negative/over refused, request), open-receivables mapping, policies matrix additions. Component: invoice form, receipt form.
e2e: the whole chain through the UI, ending with the invoice *Paid* and "Nothing is waiting to be received".

## Manual check

1. Open a delivery → **Record sales invoice** → *Record invoice* → *Unpaid* with the total.
2. **Record receipt** → lower the amount → *Partially paid* → receive the rest → *Paid*.
