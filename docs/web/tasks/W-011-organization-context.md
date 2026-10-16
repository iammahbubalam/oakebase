# W-011 — Organization context: resolve, switch, isolate

> **G3 note (2026-10-16):** the branch / warehouse / stock-point vocabulary and the branch-or-warehouse permission scopes on this page describe the model **before** core plans 25–28. The app now speaks **locations, org units and scoped access** — see `plans/G3-locations-and-scoped-access.md` and `architecture/auth-and-permissions.md`. This page is kept as history; do not follow its place or permission wording.

## Status
REVIEW — built and checked; waiting for the owner's hand check

## System
Auth & authorization

## Objective
Put the organization in the URL by code (ADR-012), resolve it on the server, and make a switch cleanly isolate data.

## Context
Almost every endpoint takes `organizationId`. `/me` now returns the user's own organization (`organization {id, code, name}`), so warehouse-only staff work too.

## Scope
- signed-in routes under `app/(app)/[org]/…`, `org` = organization code in lower case (`/demo/…`)
- `resolveOrganization(params)`: the user's own organization from `/me`; for users who may read more (super admin, `ORGANIZATION.READ` at organization scope) also `GET /organizations`; unknown or not visible → 404
- `/` redirects to `/<me.organization.code>`
- organization switcher (client leaf, only when more than one is visible) navigates to the same page in the other organization after `queryClient.clear()`
- organization timezone and base currency exposed to the formatters (W-020)

## Non-goals
- creating organizations (super-admin screen, later)

## Depends on
W-010.

## Backend endpoints
`GET /api/v1/organizations` (filters to what you may read) · `GET /api/v1/organizations/{id}`.

## Business rules
Organization codes are immutable (`UpdateOrganizationRequest` has no `code`). A user sees only organizations where they hold `ORGANIZATION.READ` at organization scope.

## Server / client
Resolution on the server (layout/page); the switcher is a client leaf.

## Data flow
The resolved organization id enters every loader and every query key (`["org", orgId, …]`).

## States
Unknown code → 404 page. A switcher only renders when the user can see more than one organization.

## Security
Organization in the URL is untrusted input — resolved against the user's own visible list, never used raw.

## Performance
`GET /organizations` once per request (cached with `React.cache`).

## Accessibility
Switcher is a labelled select/menu, keyboard operable.

## Files
- add `src/data/session/resolve-organization.ts`
- move signed-in routes under `app/(app)/[org]/`
- add `src/components/shell/organization-switcher.client.tsx`

## Acceptance
- two tabs on two organizations stay independent
- switching never shows the previous organization's rows (not even briefly)
- `/does-not-exist/…` → 404

## Tests
Unit: code resolution; component test: switcher clears the cache before navigating.

## Manual check
Sign in as `admin` (sees DEMO, MAIN, …): `/` goes to your organization; open `/demo` in tab A and `/main` in tab B; switch tab A → URL changes, tab B unaffected. Type `/nope` → 404. Sign in as `demo.store` → lands on `/demo` with no switcher.

## Risks
Moving routes under `[org]` touches every link — do it before feature screens exist.

## Open questions
none

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
2026-09-28. Signed-in routes live under `app/(app)/[org]/`; `/` redirects to the user's own
organization (or shows "No organization yet"). `data/session/resolve-organization.ts`: visible =
`GET /organizations` (backend-filtered) plus the user's own organization from `/me`; unknown code →
404; codes are matched case-insensitively. The shell layout resolves everything on the server and
passes plain props; the client `WorkspaceProvider` (browser `/me`, `localStorage` organization) is
removed. `organization-switcher.client.tsx` clears the query cache, then navigates to the same page
in the other organization — from a record page, to its list (ADR-029). Generator `ROUTE_ROOT` moved
to `[org]`. **Backend gap Q-B11:** `/me.organization` has no timezone/currency, so for staff without
`ORGANIZATION.READ` they are `null`. Checked live: admin `/` → `/main`, switcher lists DEMO and
MAIN; storekeeper → `/demo`, no switcher, menu = inventory, purchasing, sales (matches their
warehouse grants), `/main` → 404; two tabs on two organizations stay independent; `/nope` → 404.
