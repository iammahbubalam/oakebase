# W-062 — Create a sales order; price lines; confirm, cancel, close

## Status
IN_PROGRESS

## System
Feature modules

## Objective
Draft an order, price its lines, and confirm it (credit check + reservation).

## Context
The heart of order-to-cash; proves the idempotency helper on a money document.

## Scope
- create form: customer, branch, warehouse, business date, lines (product, unit, quantity, unit price — suggested via `/sales-prices/suggest`)
- price a DRAFT line (`PUT …/lines/{lineId}/price`, idempotent)
- *Confirm* (dialog: "checks the customer's credit limit and reserves stock")
- *Cancel*, *Close*

## Non-goals
- editing lines other than price (no endpoint)
- quick sale (W-066)

## Depends on
W-013, W-022, W-040, W-032, W-067 (suggested prices; optional), W-061 (detail; can ship before the list).

## Backend endpoints
- `POST /api/v1/sales-orders` → 201 `SalesOrderResponse` — SALES.SELL @ warehouse — `Idempotency-Key` **required**
- `PUT /api/v1/sales-orders/{id}/lines/{lineId}/price` → 200 `SalesOrderResponse` — SALES.SELL @ warehouse — `Idempotency-Key` **required**
- `POST /api/v1/sales-orders/{id}/confirm` → 200 `SalesOrderResponse` — SALES.SELL @ warehouse — `Idempotency-Key` **required**
- `POST /api/v1/sales-orders/{id}/cancel` → 200 `SalesOrderResponse` — SALES.MANAGE @ organization or warehouse — `Idempotency-Key` **required**
- `POST /api/v1/sales-orders/{id}/close` → 200 `SalesOrderResponse` — SALES.MANAGE @ organization or warehouse — `Idempotency-Key` **required**
- `GET /api/v1/sales-prices/suggest?organizationId*&customerId*&productId*&uomId*` → 200 `PriceSuggestionResponse` — SALES.READ (filters) @ organization

## Business rules
SO statuses DRAFT → CONFIRMED → PARTIALLY_DELIVERED → DELIVERED, plus CLOSED and CANCELLED. Confirm = credit check (`SALES.CREDIT_LIMIT_EXCEEDED`) + stock reservation, synchronous (`CLAUDE.md` rule 2). `SALES.SELL` is checked at the **selling warehouse**; cancel/close need `SALES.MANAGE` at the organization. An order is readable with `SALES.READ` at the organization **or at its warehouse** (core plan 19f.3), and the list takes `?warehouseId=` for warehouse staff. `SALES.CANNOT_CANCEL_PARTIALLY_DELIVERED`, `…CANNOT_CLOSE_NOTHING_DELIVERED`, `…SALES_ORDER_NOT_DRAFT`/`NOT_CONFIRMED`/`ALREADY_*`, `SALES.PRICE_REQUIRED`. `SALES.QUANTITY_BELOW_BASE_UNIT_PRECISION`; line units need a conversion.

## Server / client
Pattern *Document with commands* (`ui-ux-patterns.md` §4): server document view; each command is a client button + confirm dialog (W-022). Line editor client leaf.

## Data flow
Door 1 for the document; door 3 for commands via W-013 with an `Idempotency-Key` per intent (required, 428 without). Documents take no `If-Match`: a stale command comes back as a business 409 → reload the document and show the message. Invalidate the document, its list, and linked documents.

## States
loading · empty · error (describe + correlation id + retry) · success · refreshing · no-permission (`ui-ux-patterns.md`).

## Security
Commands shown only when `can(SALES.SELL, selling warehouse)` passes **and** the status allows them; the backend re-checks both.

## Performance
Within the page-type budget (`performance.md`); loaders in parallel.

## Accessibility
Labels on every input, errors announced, commands reachable by keyboard, dialogs trap focus.

## Files
- add `src/app/(app)/[org]/sales/orders/new/page.tsx`, line editor, commands

## Acceptance
- offline retry of *Save* creates one order (same key)
- confirm over the credit limit → message, order stays DRAFT
- confirm without stock → `INVENTORY.INSUFFICIENT_STOCK` message

## Tests
Component: key reuse; confirm error paths.

## Manual check
*New sales order* → customer with a small credit limit, 1 line → *Save* → DRAFT → *Confirm* → "credit limit exceeded". Raise the limit (W-040) → *Confirm* → CONFIRMED; *Reservations* (W-051) shows the hold.

## Risks
Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions
Q-11 → decided, ADR-018 (live totals)

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—

## Audit 2026-10-10 — status set back to IN_PROGRESS
See `../audit-2026-10-10.md` (findings C1–C6, M1–M8). Open gaps for this task:
- Create form, line price (`PUT …/lines/{id}/price`) and `/sales-prices/suggest` not built; `/sales/orders/new` falls into `[id]`. Command mutations bypass `useApiMutation`: Confirm shows 'Order confirmed' when the backend refused (reproduced), random Idempotency-Key per call, no invalidation/refresh, raw query key. Buttons shown to every reader. No completion notes.
- **Slice A: confirm/cancel/close fixed and tested (see audit §13). Still open: create form, line price, price suggestion.**
