# W-076 — Audit log (super admin)

## Status

REVIEW

## System

Feature modules

## Objective

Let a super admin browse the audit log by actor or entity.

## Context

Cursor list `{items, nextCursor}` (core plan 18d); super admin only.

## Scope

- list with actor/entity filters (URL)

## Non-goals

- exporting

## Depends on

W-023.

## Backend endpoints

- `GET /api/v1/audit-log?cursor&limit&actorId&entityType&entityId` → 200 `CursorPageAuditEntryView` — super admin

## Business rules

Super admin only (`AuditLogQuery`: `authorization.current().superAdmin()`).

## Server / client

Pattern _List_ (`ui-ux-patterns.md` §1): server page + rows; client load-more footer and any filter control.

## Data flow

Door 1 + 2.

## States

loading · empty · error (describe + correlation id + retry) · success · refreshing · no-permission (`ui-ux-patterns.md`).

## Security

Menu entry only for super admins.

## Performance

Within the page-type budget (`performance.md`); loaders in parallel.

## Accessibility

Labels on every input, errors announced, commands reachable by keyboard, dialogs trap focus.

## Files

- add `src/app/(app)/[org]/audit/page.tsx`

## Acceptance

- permission denials appear after a denied action

## Tests

Component.

## Manual check

As super admin, _Audit log_ → filter entity type PRODUCT → the create/archive events from W-029/W-031.

## Risks

Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions

none

## Definition of done

`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes

—

## Completion notes (plan F9, 2026-10-11)

Audit log at `/audit` for super administrators (menu entry marked `superAdminOnly`, hidden from everyone else): who (by name), what in words and in code, on what, reason; filters actor (type-ahead), entity type, entity id. Ordinary users get the polite no-access page; the backend refuses them anyway.
