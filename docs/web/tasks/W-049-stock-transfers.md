# W-049 — Stock transfer between warehouses

> **G3 note (2026-10-16):** the branch / warehouse / stock-point vocabulary and the branch-or-warehouse permission scopes on this page describe the model **before** core plans 25–28. The app now speaks **locations, org units and scoped access** — see `plans/G3-locations-and-scoped-access.md` and `architecture/auth-and-permissions.md`. This page is kept as history; do not follow its place or permission wording.

## Status
IN_PROGRESS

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

## Audit 2026-10-10 — status set back to IN_PROGRESS (historical: the gaps below were found then; the slice notes at the end say what was fixed since)
See `../audit-2026-10-10.md` (findings C1–C6, M1–M8). Open gaps for this task:
- No tests (folder has none), no loader/mapper/queries files unlike siblings, no completion notes. Page checks only INVENTORY.READ (`canTransferInventory` is never called). Link shown under INVENTORY.ADJUST.

## Slice notes since the audit (kept when the file was restored, 2026-10-11)
- **Slice C: transfer link and page use INVENTORY.TRANSFER and offer only warehouses the user may transfer at.**
