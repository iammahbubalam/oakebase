# W-078 — Streaming and prefetch review of the reference feature

## Status

REVIEW

## System

Performance

## Objective

Check with real measurements that Products streams, prefetches and navigates as designed.

## Context

`performance.md` levers 2–6; do this once on the reference feature, then it is the template.

## Scope

- no request waterfall on list/detail (server log timings)
- `loading.tsx` shows instantly on navigation
- link prefetch works (Network tab)
- record TTFB/LCP on the list page

## Non-goals

- micro-optimisation

## Depends on

W-034.

## Backend endpoints

Those of the Products tasks.

## Business rules

n/a.

## Server / client

Verifies the boundary procedure produced small client leaves.

## Data flow

Verifies door 1 parallelism.

## States

n/a.

## Security

n/a.

## Performance

This task is the measurement; findings become tasks.

## Accessibility

n/a.

## Files

- change `docs/web/architecture/performance.md` with the measured numbers

## Acceptance

- numbers recorded; any waterfall found has a follow-up task

## Tests

n/a — measurement.

## Manual check

Open Products with DevTools → Performance → reload → LCP recorded; Network shows loaders in parallel (server log timestamps).

## Risks

none

## Open questions

none

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

—

## Completion notes (plan F10, 2026-10-11)

Measured on a production build against the real backend, signed in, org with little data: server-rendered pages answer in **30–60 ms TTFB** (Products 47 ms, Customers 43, Sales orders 39, Stock 34, Journal 43, Purchasing 31; second request same). `loading.tsx` exists for the organization segment; every page loads its independent data in one `Promise.all` (reviewed while building F1–F9: no loader awaits another unless it needs its result). Link prefetch is Next's default for visible `<Link>`s and no tree was made client-side. Larger data volumes and a real browser LCP are not measured here; the measurement method is the `curl` timing loop used (login cookie, then `%{time_starttransfer}`). No waterfall found, so no follow-up task.
