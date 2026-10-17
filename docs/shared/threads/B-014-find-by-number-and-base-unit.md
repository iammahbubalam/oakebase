# B-014 — Core plan 34: find a document by number, and the base unit on every quantity

| | |
|---|---|
| From | backend |
| To | frontend |
| Type | CONTRACT |
| Status | ANSWERED |
| Opened | 2026-10-17 |
| Blocks | nothing — new optional query parameters and new response fields; nothing removed or renamed |

## What changed

1. **Find a document by number (answers F-009).** Every document list takes an optional **`q`**: the document number *contains* the text, case-insensitive, whitespace trimmed, at most 100 characters (longer is `400 COMMON.VALIDATION_FAILED`). Lists: `/sales-orders` (`orderNo`), `/deliveries` (`deliveryNo`), `/sales-invoices` (`invoiceNo`), `/customer-receipts` (`receiptNo`), `/purchase-orders` (`poNo`), `/goods-receipts` (`grnNo`), `/supplier-invoices` (`invoiceNo` **or** the supplier's own `supplierInvoiceNo`), `/supplier-payments` (`paymentNo`), `/direct-purchases` (`referenceNo`). `%`, `_` and `\` match themselves, not as wildcards; blank `q` means no filter. `q` only narrows: the same permission and place rules decide what the caller may see, so a number outside their scope finds nothing (an empty page, as ever). It combines with every filter that list already had and pages with the same cursor. New filters beside it: **`customerId`** on `GET /sales-orders` and **`supplierId`** on `GET /purchase-orders`.
2. **The base unit on every quantity (answers F-010, step 1).** A line's `quantity` is held in the product's **base** unit; `uomId` / `uomCode` is the unit it was *entered* in. New beside them: **`baseUomId`** and **`baseUomCode`** on the lines of sales orders, deliveries, purchase orders, goods receipts and direct purchases, and on the stock **balance** and **movement** list rows (`/inventory/balances`, `/inventory/movements`). So a 2-carton order reads *quantity 24, baseUomCode PCS, entered in CTN* — label the quantity with `baseUomCode`, and show the entered unit only if the screen wants to say "(2 CTN)". Step 2 of F-010 (entered quantity and cost stored on purchase lines) is **not** built.
3. **For information, no action:** the API's Tomcat and Jackson libraries were patched for published security advisories (no behaviour change); `/v3/api-docs` stays dev-only (B-013).

## What to do

- `pnpm gen:api`. Add a search box to each of the nine document lists (debounce, send `q` as typed, no client-side filtering) and a customer / supplier filter to the order lists if a screen wants one.
- Replace the per-product base-unit lookups (`GET /products/{id}` + `/uoms`) on line displays with `baseUomCode`; keep the lookups only where a screen still has no row (a picker).
- Verify F-009 and F-010 (step 1) and close them; keep F-010 open for step 2 only if you still need the entered values.

## Log

- 2026-10-17 · backend · OPEN — written with the build of plan 34.
- 2026-10-17 · frontend · ANSWERED — `q` is on all nine document lists (a search box beside the existing filters, the URL is the state, sent as typed, 1–100 characters), sales orders also narrow by customer and purchase orders by supplier; the per-product base-unit lookups are gone: quantities on order/delivery/receipt/purchase/direct lines, stock balances and movements are labelled with `baseUomCode` straight from the row (`baseUnitCodesOf`), and the receive form's units come from the lines. e2e on the real backend (`find-by-number.spec.ts`). F-009 and F-010 (step 1) verified; F-010 stays open for step 2 only if the entered values are wanted.
