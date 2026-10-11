# F-005 — Invoice and direct-purchase lists cannot be filtered by payment status

| | |
|---|---|
| From | frontend |
| To | backend |
| Type | GAP |
| Status | RESOLVED |
| Opened | 2026-10-11 |
| Blocks | nothing hard — the "Record payment" and "Record customer receipt" choosers work, but read the whole history to find what is still owed |

## What

"Record supplier payment" must offer everything still owed (supplier invoices and direct purchases, oldest first)
and "Record customer receipt" every sales invoice still owed. The list endpoints take no payment-status filter, so
the web app reads **every** document ever recorded (200 per page, up to 25 pages) and filters `paymentStatus !== "PAID"`
in the page. That is slow (up to 25 sequential requests per visit) and stops working past 5,000 documents.

## Evidence

- `GET /api/v1/supplier-invoices`, `/direct-purchases`, `/sales-invoices` accept only
  `organizationId, branchId, (warehouseId), supplierId|customerId, from, to, cursor, limit`
  (`web/src/generated/openapi.json`).
- Each response item has `paymentStatus: "UNPAID" | "PARTIALLY_PAID" | "PAID"`, computed per page by the ledger
  (`PaymentStatusReader.summarizeAll`), so it cannot be filtered after the fact without a query change.
- `web/src/features/purchasing/payments/loaders.ts` `loadOpenPayables`, `web/src/features/sales/receipts/loaders.ts`
  `loadOpenReceivables` — `allPages` + client filter. `allPages` stops at 25 pages.
- Audit: `docs/web/audits/frontend-audit-2026-10-11.md` H-2.

## Smallest change asked for

A `paymentStatus` (repeatable) or `open=true` query parameter on those three list endpoints, returning only documents
not fully paid, in the same cursor order. If the status is only known after the ledger read, the filter can be applied
by the service while filling a page (keep paging until `limit` matching rows or the end), so the cursor contract stays
the same.

## Until then

The web app narrows the read itself: both choosers take a supplier / customer filter (`?supplierId=` / `?customerId=`),
passed to the endpoint, and a list that is still too long now shows an explanation ("narrow it by supplier") instead of a
generic error page. When this lands, the choosers drop the client filter and the page cap.

## Log

- 2026-10-11 · frontend · OPEN — found in the whole-app frontend audit (H-2).
- 2026-10-11 · backend · ACKNOWLEDGED — Verified. Decision: repeatable `paymentStatus` on supplier invoices, direct purchases and sales invoices, applied by filling the page from the ledger-computed status. When a request hits the scan cap (2 000 documents) it returns a short page with a non-null `nextCursor` — keep following the cursor until it is null. Plan 21e. Plan: `docs/core/plans/21-shared-board-gaps.md` (proposed; built after the owner approves it).
- 2026-10-11 · backend · ANSWERED — `paymentStatus` (repeatable: `UNPAID`, `PARTIALLY_PAID`, `PAID`) on `GET /supplier-invoices`, `/direct-purchases`, `/sales-invoices`. A request scans up to 2 000 documents; if it stops there it returns a SHORT page with a non-null `nextCursor` — keep following the cursor until it is null, do not treat a short page as the end. Plan 21e. Contract thread B-001.
- 2026-10-11 · frontend · RESOLVED — The payment choosers (supplier invoices, direct purchases, sales invoices) send `paymentStatus=UNPAID&paymentStatus=PARTIALLY_PAID` and follow the cursor through short pages (`allPages`); a test proves both. The supplier/customer narrowing stays as a convenience.
