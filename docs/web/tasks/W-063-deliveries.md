# W-063 — Deliveries: record against an order, reverse, view

> **G3 note (2026-10-16):** the branch / warehouse / stock-point vocabulary and the branch-or-warehouse permission scopes on this page describe the model **before** core plans 25–28. The app now speaks **locations, org units and scoped access** — see `plans/G3-locations-and-scoped-access.md` and `architecture/auth-and-permissions.md`. This page is kept as history; do not follow its place or permission wording.

## Status
REVIEW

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

## Completion notes (plan D4, 2026-10-11)
Built per `../plans/D4-deliveries.md`. **Deliver goods** from a confirmed or partly delivered order's page (primary button, only for users who may sell from its warehouse) or from Sales → Deliveries → Deliver goods → choose an order → `/sales/deliveries/new?salesOrderId=`: customer, order and warehouse shown read-only, left-on (organization clock), memo, one row per line with something open pre-filled with exactly what is open ("Deliver everything open" / "Clear quantities"), a row cannot take more than is open (`SALES.OVER_DELIVERY` also shown), exact value leaving at the order's prices. Delivery page: lines with batch, link to the order, **Reverse** with its own business date (needs `SALES.SELL` at the warehouse; an invoiced delivery is refused in the dialog), and the original now shows **Reversed by DLV-…** instead of offering Reverse again (the backend flags nothing on the original; the link is found among the order's deliveries). Order page: Deliver goods button and a link to the order's deliveries. New **Sales hub** `/sales` (the menu entry opens it). Tests: mappers/remaining/reversal link, schema, deliver form (6), reverse button (2), e2e `deliveries.spec.ts` (hub; partial delivery with over-delivery refused; the rest from the list; reverse → original marked Reversed and order back to Partially delivered).
