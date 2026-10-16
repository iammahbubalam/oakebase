# W-053 — Purchase orders: list and detail

> **G3 note (2026-10-16):** the branch / warehouse / stock-point vocabulary and the branch-or-warehouse permission scopes on this page describe the model **before** core plans 25–28. The app now speaks **locations, org units and scoped access** — see `plans/G3-locations-and-scoped-access.md` and `architecture/auth-and-permissions.md`. This page is kept as history; do not follow its place or permission wording.

## Status
REVIEW

## System
Feature modules

## Objective
Find purchase orders and read one, with its lines, status and commands.

## Context
Cursor list with status filter (core plan 18d); names on header and lines (core plan 19b). Storekeepers may read purchase orders with `PURCHASING.READ` at any warehouse of the organization (core plan 19f.3).

## Scope
- list with status filter (URL)
- detail: header, lines, received quantities, commands per status

## Non-goals
- creating (W-054)

## Depends on
W-043, W-027.

## Backend endpoints
- `GET /api/v1/purchase-orders?organizationId*&status&cursor&limit` → 200 `CursorPagePurchaseOrderResponse` — PURCHASING.READ (filters) @ organization or warehouse
- `GET /api/v1/purchase-orders/{id}` → 200 `PurchaseOrderResponse` — PURCHASING.READ @ organization or warehouse

## Business rules
PO statuses DRAFT → APPROVED → PARTIALLY_RECEIVED → RECEIVED, plus CLOSED and CANCELLED; `PURCHASING.CANNOT_CANCEL_PARTIALLY_RECEIVED`, `…CANNOT_CLOSE_NOTHING_RECEIVED`, `…PURCHASE_ORDER_NOT_DRAFT`/`NOT_APPROVED`/`ALREADY_*`. VAT is deferred: no tax fields in the UI even though some codes exist (`PURCHASING.VAT_REQUIRES_SUPPLIER_BIN`).

## Server / client
Pattern *Document with commands* (`ui-ux-patterns.md` §4): server document view; each command is a client button + confirm dialog (W-022).

## Data flow
Door 1 for the document; door 3 for commands via W-013 with an `Idempotency-Key` per intent (required, 428 without). Documents take no `If-Match`: a stale command comes back as a business 409 → reload the document and show the message. Invalidate the document, its list, and linked documents.

## States
loading · empty · error (describe + correlation id + retry) · success · refreshing · no-permission (`ui-ux-patterns.md`).

## Security
Organization id from the resolved route, never a form field; buttons hidden by `can()`, the backend decides.

## Performance
Within the page-type budget (`performance.md`); loaders in parallel.

## Accessibility
Labels on every input, errors announced, commands reachable by keyboard, dialogs trap focus.

## Files
- add `src/app/(app)/[org]/purchasing/orders/**`
- add `src/features/purchasing/**`

## Acceptance
- status filter works; detail shows supplier and product names without per-row requests

## Tests
Unit: status → allowed commands; component.

## Manual check
After W-054: *Purchasing → Orders* → filter *Approved* → open one → lines with names and received quantities.

## Risks
Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions
none

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
- Mappers: `toPurchaseOrderRow`, `toPurchaseOrderDetail`, `PO_STATUS` status metadata dictionary (`DRAFT`, `APPROVED`, `PARTIALLY_RECEIVED`, `RECEIVED`, `CANCELLED`, `CLOSED`); unit-tested in `mappers.test.ts`.
- Cache keys & queries: `purchasingKeys.all`, `list`, `detail`, `fetchPurchaseOrdersPage` with status filtering.
- Loaders: `loadPurchaseOrdersScreen` (server prefetch with status filtering) and `loadPurchaseOrderDetail`.
- Policies: `canReadPurchasing`.
- UI Components: `<PurchaseOrdersTable>` cursor-paginated list with status badge, `<PurchaseOrderDetail>` showing header, supplier, dates, total amount, and line items table with received quantities.
- Routes: `/[org]/purchasing/orders` and `/[org]/purchasing/orders/[id]`.
- Verification: `pnpm check` and `pnpm build` clean and passing.

## Audit 2026-10-10 — status set back to IN_PROGRESS (historical: the gaps below were found then; the slice notes at the end say what was fixed since)
See `../audit-2026-10-10.md` (findings C1–C6, M1–M8). Open gaps for this task:
- Status filter has no UI (URL only, cast `as POStatus`); failed load renders a blank page (`return null`); no PageHeader/h1; raw ISO date and float-computed total, no MoneyText/DateTimeText.
- **Slice A: failed load shows ErrorState, heading + empty state added, `?status=` parsed by schema. Still open: status filter control, MoneyText/DateTimeText, decimal totals.**

## Slice notes since the audit (kept when the file was restored, 2026-10-11)
- **Slice C: warehouse staff can open the list (read at any warehouse).**

## Completion notes (plan F1, 2026-10-11)
Filter controls on the purchase orders list: **Status** (`SelectFilter`, URL `?status=`), shown before the data so a failing filter can always be undone.
