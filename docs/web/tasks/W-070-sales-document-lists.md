# W-070 — Sales document lists (deliveries, invoices, receipts)

> **G3 note (2026-10-16):** the branch / warehouse / stock-point vocabulary and the branch-or-warehouse permission scopes on this page describe the model **before** core plans 25–28. The app now speaks **locations, org units and scoped access** — see `plans/G3-locations-and-scoped-access.md` and `architecture/auth-and-permissions.md`. This page is kept as history; do not follow its place or permission wording.

## Status
REVIEW

## System
Feature modules

## Objective
Find sales documents without knowing their id.

## Context
Lists added by core plan 18e: deliveries, sales invoices, customer receipts — cursor pages with names; deliveries also filter by warehouse for warehouse staff.

## Scope
- one list per document type with its backend filters in the URL

## Non-goals
- none

## Depends on
W-063 … W-065 (their detail pages).

## Backend endpoints
- `GET /api/v1/deliveries?organizationId*&branchId&warehouseId&customerId&salesOrderId&from&to&cursor&limit` → 200 `CursorPageDeliveryResponse` — SALES.READ (filters) @ organization or warehouse
- `GET /api/v1/sales-invoices?organizationId*&branchId&customerId&from&to&cursor&limit` → 200 `CursorPageSalesInvoiceResponse` — SALES.READ (filters) @ organization
- `GET /api/v1/customer-receipts?organizationId*&branchId&customerId&from&to&cursor&limit` → 200 `CursorPageCustomerReceiptResponse` — SALES.READ (filters) @ organization

## Business rules
`SALES.READ`.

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
- add list routes under `src/app/(app)/[org]/sales/*`

## Acceptance
- each list pages with the shared pattern

## Tests
Component.

## Manual check
*Sales → Invoices* lists the demo invoices with customer names and payment status; filter by customer → list filtered.

## Risks
Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions
none

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—

## Completion notes (plan D4, 2026-10-11)
Deliveries part built in plan D4: list with cursor paging and URL filters parsed (warehouse, customer, order, dates, branch); filter controls and the invoices/receipts lists remain (W-064/W-065 plans).

## Completion notes (plan D5, 2026-10-11)
Plan D5: sales invoices and customer receipts lists built (cursor paging, URL filters parsed; filter controls still to come). All three sales document lists (deliveries, invoices, receipts) now exist.

## Status note (2026-10-11)
IN_PROGRESS, not BACKLOG: the deliveries, invoices and receipts lists exist (plans D4, D5). Still open: filter controls (status, dates, customer).

## Completion notes (plan F1, 2026-10-11)
Filter controls on deliveries (customer, warehouse, dates), sales invoices (customer, dates) and customer receipts (customer, dates). All three sales document lists are now complete.
