# W-063 — Deliveries: record against an order, reverse, view

## Status
BACKLOG

## System
Feature modules

## Objective
Deliver confirmed orders (partially or fully) and reverse a mistaken delivery.

## Context
Issues stock and posts COGS; consumes the reservation.

## Scope
- deliver form from the order: per line quantity, business date
- delivery view
- *Reverse* with business date

## Non-goals
- delivery routes/drivers

## Depends on
W-062.

## Backend endpoints
- `POST /api/v1/deliveries` → 201 `DeliveryResponse` — SALES.SELL @ warehouse — `Idempotency-Key` **required**
- `GET /api/v1/deliveries/{id}` → 200 `DeliveryResponse` — SALES.READ (filters) @ warehouse
- `POST /api/v1/deliveries/{id}/reverse` → 201 `DeliveryResponse` — SALES.SELL @ warehouse — `Idempotency-Key` **required**

## Business rules
`SALES.OVER_DELIVERY`, `SALES.DELIVERY_RESERVATION_INSUFFICIENT`, `SALES.DELIVERY_ALREADY_INVOICED` (cannot reverse once invoiced), `…ALREADY_REVERSED`, `…CANNOT_REVERSE_A_REVERSAL`. `SALES.SELL` at the order's warehouse.

## Server / client
Pattern *Document with commands* (`ui-ux-patterns.md` §4): server document view; each command is a client button + confirm dialog (W-022).

## Data flow
Door 1 for the document; door 3 for commands via W-013 with an `Idempotency-Key` per intent (required, 428 without). Documents take no `If-Match`: a stale command comes back as a business 409 → reload the document and show the message. Invalidate the document, its list, and linked documents.

## States
loading · empty · error (describe + correlation id + retry) · success · refreshing · no-permission (`ui-ux-patterns.md`).

## Security
Commands shown only when `can(SALES.SELL, order's warehouse)` passes **and** the status allows them; the backend re-checks both.

## Performance
Within the page-type budget (`performance.md`); loaders in parallel.

## Accessibility
Labels on every input, errors announced, commands reachable by keyboard, dialogs trap focus.

## Files
- add `src/app/(app)/[org]/sales/deliveries/**`

## Acceptance
- partial delivery → PARTIALLY_DELIVERED; reverse → stock back

## Tests
Component.

## Manual check
Confirmed order of 100 → *Deliver* 60 → PARTIALLY_DELIVERED, stock −60 → *Reverse* → stock +60.

## Risks
Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions
none

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—
