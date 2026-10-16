# W-081 — Race-protection tests

## Status

REVIEW

## System

Reliability & security

## Objective

Prove the race protections in `data-flow.md` with automated tests.

## Context

Double submit, rapid filter changes, organization switch mid-request, two tabs.

## Scope

- component tests: double submit sends one key; superseded filter responses never render
- E2E: switch organization mid-load never shows the old organization's rows; two tabs on two organizations stay isolated

## Non-goals

- load testing

## Depends on

W-034, W-011, W-062.

## Backend endpoints

Products and sales-order endpoints.

## Business rules

As in the tasks exercised.

## Server / client

n/a.

## Data flow

Verifies `data-flow.md` → Race protection.

## States

n/a.

## Security

Organization isolation is a security property.

## Performance

n/a.

## Accessibility

n/a.

## Files

- add tests under `src/**` and `web/e2e/races.spec.ts`

## Acceptance

- all pass 5 runs in a row

## Tests

This task is the tests.

## Manual check

`pnpm test` and `pnpm e2e races` → pass.

## Risks

Flaky timing — use deterministic delays in stubs, auto-waiting in Playwright.

## Open questions

none

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

—

## Completion notes (plan F10, 2026-10-11)

Unit: two presses of the same intent carry the same Idempotency-Key; a slow answer for a filter the user has left never replaces the new rows; two organizations never share a cached list; `useSubmitForm` ignores a second submit while one runs (E4/E5). e2e `races.spec.ts`: two tabs on two organizations stay isolated, switching organization shows only the new rows even with a slow answer, a double click on Save makes one record.
