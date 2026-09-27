# W-050 — Stock movement ledger

## Status
BLOCKED

## System
Feature modules

## Objective
Browse a warehouse's movements with product, reason and date filters.

## Context
Uses the old cursor shape today (`MovementPage`, G-2); core plan 18d moves it to `{items,nextCursor}`.

## Scope
- list per warehouse; filters product, reason, from/to (URL)
- link to the source document when the backend provides one

## Non-goals
- editing (append-only)

## Depends on
W-048; **core plan 18d** (Q-B08); product names for rows (Q-B07).

## Backend endpoints
- `GET /api/v1/inventory/movements?warehouseId*&productId&reasonCode&from&to&cursorOccurredAt&cursorId&limit` — Stock movement ledger — INVENTORY.READ (filters) @ warehouse

## Business rules
`INVENTORY.READ` at the warehouse; movement types RECEIPT, ISSUE, ADJUSTMENT_IN/OUT, TRANSFER_IN/OUT.

## Server / client
Pattern *List* (`ui-ux-patterns.md` §1): server page + rows; client load-more footer and any filter control.

## Data flow
Door 1 + 2 (cursor list).

## States
loading · empty · error (describe + correlation id + retry) · success · refreshing · no-permission (`ui-ux-patterns.md`).

## Security
Organization id from the resolved route, never a form field; buttons hidden by `can()`, the backend decides.

## Performance
Within the page-type budget (`performance.md`); loaders in parallel.

## Accessibility
Labels on every input, errors announced, commands reachable by keyboard, dialogs trap focus.

## Files
- add `src/app/(app)/[org]/inventory/movements/page.tsx`

## Acceptance
- filters in the URL; load more works

## Tests
Component.

## Manual check
After W-048/W-049, *Movements* for WH-MAIN shows the adjustment and the transfer out, newest first.

## Risks
Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions
Q-B07, Q-B08

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—
