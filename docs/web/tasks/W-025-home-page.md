# W-025 — Home page

> **G3 note (2026-10-16):** the branch / warehouse / stock-point vocabulary and the branch-or-warehouse permission scopes on this page describe the model **before** core plans 25–28. The app now speaks **locations, org units and scoped access** — see `plans/G3-locations-and-scoped-access.md` and `architecture/auth-and-permissions.md`. This page is kept as history; do not follow its place or permission wording.

## Status
IN_PROGRESS

## System
Feature modules

## Objective
A server-rendered home page that shows only what the backend provides, per Q-09.

## Context
Today `app/(app)/page.tsx` is a client page listing module cards.

## Scope
**Already done by W-010/W-011 (2026-09-28):** the home page is a Server Component at `app/(app)/[org]/page.tsx` with the user's name and shortcuts filtered by `visibleMenu`. What remains: today's due deliveries (ADR-021) and the first-run prompt.

- Server Component
- module shortcuts filtered by permission (ADR-013 menu order)
- first-run banner while the organization still carries the seeded name "Main Organization" (ADR-015)
- today's due deliveries for users with `SALES.READ` (ADR-016)
- a user whose only capability is selling at one warehouse is redirected to Quick sale (ADR-013)

## Non-goals
- dashboards or metrics the backend does not compute

## Depends on
W-023.

## Backend endpoints
(if Q-09) `GET /api/v1/recurring-order-templates/due?organizationId&date` — SALES.READ @ org.

## Business rules
Reporting is deferred (`CLAUDE.md` → Do not).

## Server / client
Server; no client leaves unless Q-09 adds one.

## Data flow
Door 1 only.

## States
loading skeleton; empty (no modules); error.

## Security
n/a.

## Performance
No client JS beyond the shell.

## Accessibility
Headings in order; shortcuts are links.

## Files
- change `src/app/(app)/[org]/page.tsx`
- add `src/features/organization/home/components/company-details-banner.tsx` (if Q-08)

## Acceptance
- View Source contains the shortcuts
- the banner shows for "Main Organization" and disappears after renaming

## Tests
Component: shortcut filtering.

## Manual check
Sign in → home shows your modules. With the seeded name, the banner shows; rename the organization (W-035) → banner gone.

## Risks
none

## Open questions
Q-06 → decided, ADR-013, Q-08 → decided, ADR-015, Q-09 → decided, ADR-016

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—

## Status note (2026-10-11)
IN_PROGRESS, not BACKLOG: the home page itself exists (W-010/W-011). Today's due deliveries (ADR-021) and the first-run banner (`home-shortcuts.tsx`) are built. Still open: the redirect for sell-only users.

## Completion notes (plan F5, 2026-10-11)
The Home card of today's scheduled deliveries now links to Due deliveries (`/sales/due`) where the drafts are prepared. The first-run banner is built (principal review 2026-10-12). Still open: the redirect for sell-only users.
