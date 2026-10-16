# W-021 — Status badges with exhaustive status meta

## Status

REVIEW — built and checked; waiting for the owner's hand check

## System

Design system

## Objective

Show every backend status as a labelled badge, and make a new backend status break the build instead of rendering nothing.

## Context

Rule J2. Enums arrive as generated string unions (e.g. `SalesOrderStatus`).

## Scope

- `domain/lifecycle-status.ts` (ACTIVE/ARCHIVED shared)
- per-feature status meta files later use the same `satisfies Record<Status, Meta>` pattern
- `components/patterns/status-badge.tsx` using W-016 tokens

## Non-goals

- state machines in the UI

## Depends on

W-016.

## Backend endpoints

n/a.

## Business rules

Labels are the business words (Draft, Confirmed, Partially delivered…).

## Server / client

Server component.

## Data flow

n/a.

## States

n/a.

## Security

n/a.

## Performance

n/a.

## Accessibility

Text always present; colour is secondary.

## Files

- add `src/domain/lifecycle-status.ts`, `src/components/patterns/status-badge.tsx` (+ tests)

## Acceptance

- removing a status from the meta map is a type error

## Tests

Type-level test (`tsc`) + unit for labels.

## Manual check

Visible on the Products list (Active/Archived) after W-027.

## Risks

none

## Open questions

none

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

2026-09-28. `domain/status.ts` (`StatusTone`, `StatusMeta`), `domain/lifecycle-status.ts`
(`LIFECYCLE_STATUS … satisfies Record<LifecycleStatus, StatusMeta>` — a missing status is a type error,
proven with `@ts-expect-error`), `components/patterns/status-badge.tsx` (text always present, tone
colours from W-016). Seen on the Products list: _Active_ green, _Archived_ grey.
