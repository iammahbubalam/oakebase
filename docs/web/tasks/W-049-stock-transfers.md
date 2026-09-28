# W-049 — Stock transfer between warehouses

## Status
BACKLOG

## System
Feature modules

## Objective
Move stock from one warehouse to another in one command.

## Context
Checked at both warehouses (`INVENTORY.TRANSFER`).

## Scope
- form: from, to, product, batch, quantity, business date/time
- result: both movements

## Non-goals
- in-transit tracking (TRANSIT warehouses are a manual convention)

## Depends on
W-048.

## Backend endpoints
- `POST /api/v1/inventory/transfers` → 201 `TransferResultView` — INVENTORY.TRANSFER @ warehouse — `Idempotency-Key` **required**

## Business rules
`INVENTORY.SAME_WAREHOUSE_TRANSFER`; transfers keep the reserved floor (cannot move reserved stock); EXPIRED/BLOCKED batches cannot be transferred (plan 17); `INVENTORY.INSUFFICIENT_STOCK`.

## Server / client
Pattern *Form* (`ui-ux-patterns.md` §3): server page loads options (id + label only); the form is a client leaf.

## Data flow
Door 3, `Idempotency-Key` required; invalidates stock reads of both warehouses.

## States
loading · empty · error (describe + correlation id + retry) · success · refreshing · no-permission (`ui-ux-patterns.md`).

## Security
Commands shown only when `can(INVENTORY.TRANSFER, both warehouses)` passes **and** the status allows them; the backend re-checks both.

## Performance
Within the page-type budget (`performance.md`); loaders in parallel.

## Accessibility
Labels on every input, errors announced, commands reachable by keyboard, dialogs trap focus.

## Files
- add `src/app/(app)/[org]/inventory/transfers/new/page.tsx`

## Acceptance
- same warehouse twice → field error
- blocked batch → message

## Tests
Component.

## Manual check
*Transfer* 10 from WH-MAIN to a RETAIL warehouse → saved; choose the same warehouse twice → error.

## Risks
Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions
none

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—
