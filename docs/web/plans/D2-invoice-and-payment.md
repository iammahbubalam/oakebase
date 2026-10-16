# Plan D2 — Purchasing: supplier invoice from a receipt, payment against an open document

> **G3 note (2026-10-16):** the branch / warehouse / stock-point vocabulary and the branch-or-warehouse permission scopes on this page describe the model **before** core plans 25–28. The app now speaks **locations, org units and scoped access** — see `plans/G3-locations-and-scoped-access.md` and `architecture/auth-and-permissions.md`. This page is kept as history; do not follow its place or permission wording.

Status: **BUILT 2026-10-10 (awaiting hand check)** — approved by the owner's "ok / continue" after D1 (2026-10-10)**. Closes W-056 and W-057 (audit P-10, P-16, P-17).
Same UX principles as `D1-purchasing-create-flow.md` (one primary action, defaults do the work, no id typed, exact live totals,
safe retry, phone-capable, no dead ends).

## The flow

```
Goods receipt page ─[Record supplier invoice]→ invoice form (pre-filled from the receipt) → Invoice page
   ─[Record payment]→ payment form (pre-filled: document, supplier, amount = what is outstanding) → Payment page
Direct purchase page ─[Record payment]→ (same payment form)
Invoices list ─[New supplier invoice]→ choose a receipt → form        Payments list ─[Record payment]→ choose an open document → form
```

## Scope

- **Invoice form** `/purchasing/invoices/new?receiptId=`: supplier and branch come from the receipt (read-only summary); the user types
  the supplier's invoice number, invoice date (default today in the organization's zone), due date (optional — empty uses the supplier's
  payment terms; the backend's `DUE_DATE_UNRESOLVABLE` lands on the field), arrived-at (default now), memo. One row per receipt line:
  product, received quantity, **quantity to bill** (pre-filled with the received quantity), unit cost (pre-filled with the receipt's);
  a row left empty is not billed; live exact line and invoice totals. Without `receiptId`: a list of receipts to choose from.
- **Payment form** `/purchasing/payments/new?documentType=&documentId=`: document, supplier and branch shown read-only; amount
  pre-filled with what is outstanding and limited to it; method, reference, paid-at (default now), memo. Without a document: the list of
  everything still open (invoices and direct purchases, oldest first, with outstanding amounts) to choose from.
- Next-step buttons: Receipt page → **Record supplier invoice**; Invoice page and Direct purchase page → **Record payment** (when
  something is outstanding and the user may pay); list headers → **New supplier invoice** / **Record payment**.

Out: tax codes on invoice lines (VAT deferred), paying several documents at once (one document per payment — backend rule),
editing or reversing an invoice/payment (corrections are reversing entries — a later task), supplier statement changes (F-004 pending).

## Backend contract (verified in `core/` and the generated types)

`POST /api/v1/supplier-invoices` (Idempotency-Key required): `organizationId, branchId, supplierId, supplierInvoiceNo, invoiceDate, dueDate?, occurredAt,
memo?, lines[{goodsReceiptLineId, quantity, unitCost, taxCodeId?}]`; `PURCHASING.INVOICE` @ organization. Refusals: `DUPLICATE_SUPPLIER_INVOICE_NO`,
`INVOICE_EXCEEDS_RECEIPT`, `DUE_DATE_UNRESOLVABLE`, `GOODS_RECEIPT_ALREADY_INVOICED`. `POST /api/v1/supplier-payments` (Idempotency-Key required):
`organizationId, branchId, supplierId, amount, paymentMethod, reference?, occurredAt, memo?, paidDocumentType, paidDocumentId`; `PURCHASING.PAY` @ organization;
refusals `ALLOCATION_EXCEEDS_REMAINING_BALANCE`, `PAID_DOCUMENT_NOT_FOUND`. The receipt response carries `branchId`, `supplierId` and its lines
(`id`, `quantity`, `unitCost`); invoice and direct purchase responses carry `amountOutstanding` and `paymentStatus`.

## Files

Invoices: `invoices/schemas.ts` (factory with per-row maximum, request builder, totals) · `loaders.ts` (`loadInvoiceContext`, `loadInvoiceableReceipts`) ·
`components/invoice-form.client.tsx` (rewrite) · `components/receipts-to-invoice.tsx` · `mutations.ts` (takes the request body) · route `invoices/new/page.tsx`
· invoice detail button · invoices list button. Payments: `payments/schemas.ts` · `loaders.ts` (`loadPayableDocument`, `loadOpenPayables`) ·
`components/payment-form.client.tsx` (rewrite) · `components/open-payables.tsx` · `mutations.ts` · route `payments/new/page.tsx` · buttons on invoice detail,
direct purchase detail, payments list. Receipt detail: Record supplier invoice button. e2e: extend `purchasing-flow.spec.ts` (receipt → invoice → payment →
invoice shows *Paid*).

## Tests

Unit: invoice schema (row maximum, ≥ 1 row billed, due ≥ invoice date, request body, exact totals), payment schema (0, negative, over outstanding refused;
exact outstanding), open-payables filtering. Component: invoice form (pre-fill, empty row skipped, over quantity blocked, refusal on the right field), payment
form (pre-filled amount, cannot exceed outstanding, request body). e2e: the second half of the chain through the UI, ending with the invoice *Paid* and nothing
left in "choose a document".

## Manual check

1. Open a goods receipt → **Record supplier invoice** → fill the supplier's invoice number → *Save* → the invoice page shows *Unpaid* with the amount.
2. **Record payment** → the amount is the whole outstanding; lower it to pay part → *Partially paid*; pay the rest → *Paid* and no payment button.
3. *Payments → Record payment* lists only what is still open.
