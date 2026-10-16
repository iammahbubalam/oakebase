# W-061 — Sales orders: list and detail

> **G3 note (2026-10-16):** the branch / warehouse / stock-point vocabulary and the branch-or-warehouse permission scopes on this page describe the model **before** core plans 25–28. The app now speaks **locations, org units and scoped access** — see `plans/G3-locations-and-scoped-access.md` and `architecture/auth-and-permissions.md`. This page is kept as history; do not follow its place or permission wording.

## Status
REVIEW

## System
Feature modules

## Objective
Find sales orders and read one with lines, delivered quantities, status and commands.

## Context
Cursor list `{items, nextCursor}` with status and warehouse filters (core plan 18d); header and lines carry customer, warehouse, product and unit codes and names (core plan 19b).

## Scope
- list with status filter and, for warehouse staff, their warehouse (both in the URL)
- detail with lines (ordered/delivered), totals from the backend, commands per status and scope
- links to deliveries/invoices of the order (their lists filter by order)

## Non-goals
- create (W-062)

## Depends on
W-040, W-027.

## Backend endpoints
- `GET /api/v1/sales-orders?organizationId*&warehouseId&status&cursor&limit` → 200 `CursorPageSalesOrderResponse` — SALES.READ (filters) @ organization or warehouse
- `GET /api/v1/sales-orders/{id}` → 200 `SalesOrderResponse` — SALES.READ (filters) @ warehouse

## Business rules
SO statuses DRAFT → CONFIRMED → PARTIALLY_DELIVERED → DELIVERED, plus CLOSED and CANCELLED. Confirm = credit check (`SALES.CREDIT_LIMIT_EXCEEDED`) + stock reservation, synchronous (`CLAUDE.md` rule 2). `SALES.SELL` is checked at the **selling warehouse**; cancel/close need `SALES.MANAGE` at the organization. An order is readable with `SALES.READ` at the organization **or at its warehouse** (core plan 19f.3), and the list takes `?warehouseId=` for warehouse staff. `SALES.CANNOT_CANCEL_PARTIALLY_DELIVERED`, `…CANNOT_CLOSE_NOTHING_DELIVERED`, `…SALES_ORDER_NOT_DRAFT`/`NOT_CONFIRMED`/`ALREADY_*`, `SALES.PRICE_REQUIRED`.

## Server / client
Pattern *Document with commands* (`ui-ux-patterns.md` §4): server document view; each command is a client button + confirm dialog (W-022).

## Data flow
Door 1 for the document; door 3 for commands via W-013 with an `Idempotency-Key` per intent (required, 428 without). Documents take no `If-Match`: a stale command comes back as a business 409 → reload the document and show the message. Invalidate the document, its list, and linked documents.

## States
loading · empty · error (describe + correlation id + retry) · success · refreshing · no-permission (`ui-ux-patterns.md`).

## Security
Commands shown only when `can(SALES.SELL / SALES.MANAGE, order's warehouse)` passes **and** the status allows them; the backend re-checks both.

## Performance
Within the page-type budget (`performance.md`); loaders in parallel.

## Accessibility
Labels on every input, errors announced, commands reachable by keyboard, dialogs trap focus.

## Files
- add `src/app/(app)/[org]/sales/orders/**`
- add `src/features/sales/**`

## Acceptance
- commands shown match status × scope
- names without per-row lookups

## Tests
Unit: status × permission → commands table.

## Manual check
After W-062: *Sales → Orders* → filter *Confirmed* → open → *Deliver* visible only for a user who may sell in that warehouse.

## Risks
Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions
none

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
- Data Layer: `salesOrdersKeys`, `fetchSalesOrdersPage`, `loadSalesOrdersScreen`, `loadSalesOrderDetail`, `canReadSales`, `canSellSales`, `canManageSales`.
- Mappers: `toSalesOrderRow`, `toSalesOrderDetail`, `SO_STATUS` metadata; unit-tested in `mappers.test.ts`.
- Schemas: `salesOrderFiltersSchema` with optional `status`, `warehouseId`, `customerId`, `from`, `to`.
- UI Components: `<SalesOrdersTable>` (cursor-paginated list with status badge), `<SalesOrderDetailView>` (header + summary + line table with ordered/delivered quantities and line totals).
- Routes: `/[org]/sales/orders` (list), `/[org]/sales/orders/[id]` (detail).
- Sales Manifest: `manifest.ts` flipped to `ready: true` for Sales area.
- Verification: `pnpm check` and `pnpm build` passing with zero errors.

## Audit 2026-10-10 — status set back to IN_PROGRESS (historical: the gaps below were found then; the slice notes at the end say what was fixed since)
See `../audit-2026-10-10.md` (findings C1–C6, M1–M8). Open gaps for this task:
- Status/warehouse filters have no UI; warehouse-staff view not built (org-scope-only `canReadSales`); failed load blank; no links to deliveries/invoices; float-computed total, raw dates. Commands: see W-062.
- **Slice A: error/empty/heading, filters parsed, detail rejects other-org order, commands correct and gated. Still open: filter controls, warehouse-staff scope (slice C), formatting, links to deliveries/invoices.**

## Slice notes since the audit (kept when the file was restored, 2026-10-11)
- **Slice C: warehouse-staff read access works (e2e); filter controls still open.**

## Completion notes (plan F1, 2026-10-11)
Filter controls on the sales orders list: **Status** and **Warehouse**. The backend takes no customer or date filter on this endpoint, so none is offered.
