# W-034 — Products end to end against the real backend

## Status

REVIEW — built and checked; waiting for the owner's hand check

## System

Quality system

## Objective

Prove the reference feature works through the real proxy, cookies and backend.

## Context

Rule L3; closes the reference feature.

## Scope

- E2E: sign in → list → create (with a backend field error first) → detail → edit → concurrent edit gets 412 → archive → activate → load more over 60 products

## Non-goals

- visual regression

## Depends on

W-026, W-027 … W-033.

## Backend endpoints

Those of W-027 … W-033.

## Business rules

As in those tasks.

## Server / client

n/a.

## Data flow

n/a.

## States

Exercises error, stale and empty states.

## Security

Runs as a dedicated test user created per run where possible.

## Performance

Suite under 60 s.

## Accessibility

n/a.

## Files

- add `web/e2e/products.spec.ts`

## Acceptance

- passes three times in a row locally

## Tests

This task is the test.

## Manual check

Backend on `oakebase_web` + `pnpm dev`; `pnpm e2e products` → passes. Then the owner repeats the manual checks of W-027 … W-033 once in the browser.

## Risks

Test data accumulates in the throwaway DB — codes are unique per run.

## Open questions

none

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

2026-09-28. `e2e/products.spec.ts` (serial, 7 tests) in a **fresh organization per run** with its own
unit and 60 products: first page from the server with **zero** browser list requests, _Load more_ →
exactly one request, 60 rows, button gone; search in the URL survives reload; create refused on
_Code_ (focused, `aria-invalid`) then batch-tracked needs shelf life, then saved → detail; edit keeps
fields it did not show; concurrent edit in two tabs → stale banner, input kept, _Reload_ shows the
other save; archive via the dialog (Cancel focused) → only _Activate_ → activate; unknown id → not
found. **10 passed, three runs in a row, ~21 s each** (budget 60 s). Runs as the bootstrap admin: a
dedicated test user needs role assignment (W-045) — to switch once that exists.
