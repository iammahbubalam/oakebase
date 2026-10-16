# W-085 — Critical business flows end to end

## Status

REVIEW

## System

Quality system

## Objective

Prove the two flows the business runs on work through the whole web app and backend.

## Context

Rule L1; mirrors `CLAUDE.md` test 9 from the UI side.

## Scope

- purchase → receive → bill → pay (stock and AP visible in the UI)
- order → confirm → deliver → invoice → receive (stock, AR; statement balance back to 0)

## Non-goals

- every edge case (those are unit/component tests)

## Depends on

W-054 … W-057, W-062 … W-065, W-026.

## Backend endpoints

Those of the tasks above.

## Business rules

As in those tasks.

## Server / client

n/a.

## Data flow

n/a.

## States

n/a.

## Security

Runs as users with the minimum roles for each step where possible.

## Performance

Suite under 3 min.

## Accessibility

n/a.

## Files

- add `web/e2e/flows/*.spec.ts`

## Acceptance

- both flows pass three times in a row

## Tests

This task is the tests.

## Manual check

`pnpm e2e flows` → 2 passed; then the owner walks both flows once by hand.

## Risks

Depends on many screens — run it as they land, not only at the end.

## Open questions

none

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

—

## Completion notes (plan F10, 2026-10-11)

The two chains run through the UI in `purchasing-flow.spec.ts` and `sales-flow.spec.ts`, now ending with the checks this task asks for: after buy → receive → bill → pay, stock on hand shows the received quantities, the supplier's statement lists one invoice and two payments ending at 0.0000, and the trial balance says debits equal credits; after order → confirm → deliver → invoice → receive, stock went down by the delivered quantity, the customer's statement ends at 0.0000 and the books agree. Both pass repeatedly in the full run.
