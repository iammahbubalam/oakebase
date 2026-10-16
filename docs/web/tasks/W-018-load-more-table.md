# W-018 — Table pattern with load-more footer and all states

## Status

REVIEW — built and checked; waiting for the owner's hand check

## System

Design system

## Objective

Compose lists from `Table` parts with a shared footer for loading more, empty and error rows — no universal table.

## Context

Rules H3, H6; `design-system.md` → "What must NOT become a component".

## Scope

- `components/patterns/load-more-footer.client.tsx`
- empty-row and error-row patterns
- numeric column helper (right-aligned, tabular figures)
- row-as-link keyboard behaviour

## Non-goals

- column config objects, sorting UI (backend has no sort), virtualization

## Depends on

W-014, W-016.

## Backend endpoints

n/a.

## Business rules

No total count, no page numbers (rule D9).

## Server / client

Server table + client footer.

## Data flow

Footer drives the infinite query.

## States

loading more, end, error with retry, empty.

## Security

n/a.

## Performance

Measure render of 200 rows; virtualize only if slow.

## Accessibility

Table semantics kept; footer button labelled with what it loads.

## Files

- add `src/components/patterns/{load-more-footer.client,table-states}.tsx`

## Acceptance

- used by two features (Products, Categories) before it counts as a pattern (rule B7)

## Tests

Component: footer states.

## Manual check

Covered in W-027 and W-039.

## Risks

none

## Open questions

none

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

2026-09-28. `components/patterns/load-more-footer.client.tsx`: "Load more <noun>" while the backend has
more, a spinner while loading, the error with _Try again_ when a page fails (rows stay), a polite
announcement of how many rows arrived; renders nothing at the end of the list. Empty and error states
reuse `EmptyState` / `ErrorState`. Tables are composed per screen from `Table` parts — no column
config. First user: Products (W-027); it counts as a proven pattern once Categories (W-039) uses it too.
