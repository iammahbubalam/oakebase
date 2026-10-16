# W-015 — URL state: parse search parameters with a schema

## Status

REVIEW — built and checked; waiting for the owner's hand check

## System

Data architecture

## Objective

Filters, tab and date range live in the URL, parsed and defaulted in one place per page.

## Context

Rule D4; `data-security.md`: URL parameters are untrusted input.

## Scope

- `lib/url/search-params.ts`: parse `searchParams` (async in Next 16) with a schema, drop unknown keys, default missing ones
- `useUpdateSearchParams()` client helper that replaces (not pushes) on filter changes
- `safeNext` lives here (moved in W-002)

## Non-goals

- cursor in the URL (never)

## Depends on

W-002 (which schema library in the browser).

## Backend endpoints

n/a.

## Business rules

Only filters the backend supports are ever exposed.

## Server / client

Parse on the server (page); update from a client leaf.

## Data flow

Parsed params feed both the loader and the query key.

## States

Invalid params fall back to defaults silently (no error page for a mistyped filter).

## Security

Unknown and malformed params ignored.

## Performance

n/a.

## Accessibility

Filter controls reflect the URL so back/forward is predictable.

## Files

- add `src/lib/url/search-params.ts` (+ test)

## Acceptance

- `?stage=CUSTOMER&x=1` parses to `{stage: "CUSTOMER"}`
- `?stage=nonsense` falls back to all

## Tests

Unit.

## Manual check

Covered in W-040 (customers by stage): pick _Lead_ → URL shows `?stage=LEAD` → refresh → still filtered → Back → previous filter.

## Risks

none

## Open questions

Q-12 → decided, ADR-019

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

2026-09-28. `lib/url/search-params.ts`: `parseSearchParams(fields, raw)` — one zod/mini schema per
parameter, unknown parameters dropped, first of repeated values, malformed → the field's default;
`toSearchString` (sorted keys, empties dropped, so the same filters always make the same URL and
key). `lib/url/use-update-search-params.ts`: replaces the history entry and keeps the other
parameters and the scroll position. Tests: the task's two examples, repeated values, length limits,
encoding, the hook's replace-not-push.
