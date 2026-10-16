# W-060 — Purchasing document lists (receipts, invoices, payments, direct purchases)

> **G3 note (2026-10-16):** the branch / warehouse / stock-point vocabulary and the branch-or-warehouse permission scopes on this page describe the model **before** core plans 25–28. The app now speaks **locations, org units and scoped access** — see `plans/G3-locations-and-scoped-access.md` and `architecture/auth-and-permissions.md`. This page is kept as history; do not follow its place or permission wording.

## Status
REVIEW

## System
Feature modules

## Objective
Find purchasing documents without knowing their id.

## Context
Lists added by core plan 18e: goods receipts, supplier invoices, supplier payments, direct purchases — cursor pages with names.

## Scope
- one list per document type with its backend filters (branch, warehouse, supplier, order, date range — see the endpoints) in the URL

## Non-goals
- none

## Depends on
W-055 … W-058 (their detail pages).

## Backend endpoints
- `GET /api/v1/goods-receipts?organizationId*&branchId&warehouseId&supplierId&purchaseOrderId&from&to&cursor&limit` → 200 `CursorPageGoodsReceiptResponse` — PURCHASING.READ (filters) @ organization or warehouse
- `GET /api/v1/supplier-invoices?organizationId*&branchId&supplierId&from&to&cursor&limit` → 200 `CursorPageSupplierInvoiceResponse` — PURCHASING.READ (filters) @ organization
- `GET /api/v1/supplier-payments?organizationId*&branchId&supplierId&from&to&cursor&limit` → 200 `CursorPageSupplierPaymentResponse` — PURCHASING.READ (filters) @ organization
- `GET /api/v1/direct-purchases?organizationId*&branchId&warehouseId&supplierId&from&to&cursor&limit` → 200 `CursorPageDirectPurchaseResponse` — PURCHASING.READ (filters) @ organization or warehouse

## Business rules
`PURCHASING.READ`; 404/empty for out-of-scope organizations.

## Server / client
Pattern *List* (`ui-ux-patterns.md` §1): server page + rows; client load-more footer and any filter control.

## Data flow
Door 1 + 2.

## States
loading · empty · error (describe + correlation id + retry) · success · refreshing · no-permission (`ui-ux-patterns.md`).

## Security
Organization id from the resolved route, never a form field; buttons hidden by `can()`, the backend decides.

## Performance
Within the page-type budget (`performance.md`); loaders in parallel.

## Accessibility
Labels on every input, errors announced, commands reachable by keyboard, dialogs trap focus.

## Files
- add list routes under `src/app/(app)/[org]/purchasing/*`

## Acceptance
- each list pages with the shared pattern

## Tests
Component.

## Manual check
*Purchasing → Receipts* lists the demo company's receipts; filter by supplier → URL updated, list filtered; open one → its detail.

## Risks
Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions
none

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
- Goods Receipts Register: `fetchGoodsReceiptsPage`, `loadGoodsReceiptsScreen`, `<GoodsReceiptsTable>`, `<GoodsReceiptDetailView>` with `<ReverseReceiptButton>`, and routes `/[org]/purchasing/receipts` and `/[org]/purchasing/receipts/[id]`.
- Supplier Invoices Register: `fetchSupplierInvoicesPage`, `loadSupplierInvoicesScreen`, `<SupplierInvoicesTable>`, `<SupplierInvoiceDetailView>`, and routes `/[org]/purchasing/invoices` and `/[org]/purchasing/invoices/[id]`.
- Supplier Payments Register: `fetchSupplierPaymentsPage`, `loadSupplierPaymentsScreen`, `<SupplierPaymentsTable>`, `<SupplierPaymentDetailView>`, and routes `/[org]/purchasing/payments` and `/[org]/purchasing/payments/[id]`.
- Direct Purchases Register: `fetchDirectPurchasesPage`, `loadDirectPurchasesScreen`, `<DirectPurchasesTable>`, `<DirectPurchaseDetailView>`, and routes `/[org]/purchasing/direct` and `/[org]/purchasing/direct/[id]`.
- Purchasing Hub: `/[org]/purchasing` overview page linking all 5 registers and workflows; `manifest.ts` flipped to `ready: true`.
- Verification: `pnpm check` and `pnpm build` passing with zero errors.

## Audit 2026-10-10 — status set back to IN_PROGRESS (historical: the gaps below were found then; the slice notes at the end say what was fixed since)
See `../audit-2026-10-10.md` (findings C1–C6, M1–M8). Open gaps for this task:
- None of the five lists has a filter control or URL parsing (task: backend filters in the URL); failed load blank; no PageHeader/h1; direct-purchases list has no EmptyState; raw ISO dates, unformatted amounts.
- **Slice A: failed load shows ErrorState, headings + empty states, URL filters parsed by schema. Still open: filter controls, formatting.**

## Slice notes since the audit (kept when the file was restored, 2026-10-11)
- **Slice B: amounts and dates formatted on all five lists.**

## Completion notes (plan F1, 2026-10-11)
Filter controls on goods receipts (supplier, warehouse, dates), supplier invoices (supplier, dates), supplier payments (supplier, dates) and direct purchases (supplier, warehouse, dates). Parties include archived ones. Dates are converted to the organization's day boundaries (`to` inclusive).
