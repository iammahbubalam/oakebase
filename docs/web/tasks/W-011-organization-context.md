# W-011 — Organization context: resolve, switch, isolate

## Status
BLOCKED

## System
Auth & authorization

## Objective
Make the selected organization something the server knows, every request carries, and a switch cleanly isolates.

## Context
Today it lives in `localStorage` (server-blind, shared between tabs). Almost every endpoint takes `organizationId`.

## Scope
- per Q-05 (recommended: URL segment by organization code) — `app/(app)/[org]/…` with `resolveOrganization(params)` (loads `GET /organizations`, matches the code, 404 if not visible)
- `/` redirects to the user's organization (the only one, or the last used — a non-sensitive cookie preference)
- organization switcher (client leaf) navigates to the same page in the other organization and clears the query cache
- timezone and base currency exposed to formatters

## Non-goals
- creating organizations (super-admin screen, later)

## Depends on
W-010; **Q-05**; Q-B01 for branch/warehouse-only users.

## Backend endpoints
`GET /api/v1/organizations` (filters to what you may read) · `GET /api/v1/organizations/{id}`.

## Business rules
Organization codes are immutable (`UpdateOrganizationRequest` has no `code`). A user sees only organizations where they hold `ORGANIZATION.READ` at organization scope.

## Server / client
Resolution on the server (layout/page); the switcher is a client leaf.

## Data flow
The resolved organization id enters every loader and every query key (`["org", orgId, …]`).

## States
Unknown code → 404 page; zero visible organizations → a clear "No organization available to your account" page (Q-B01).

## Security
Organization in the URL is untrusted input — resolved against the user's own visible list, never used raw.

## Performance
`GET /organizations` once per request (cached with `React.cache`).

## Accessibility
Switcher is a labelled select/menu, keyboard operable.

## Files
- add `src/data/session/resolve-organization.ts`
- move signed-in routes under `app/(app)/[org]/`
- add `src/components/layout/organization-switcher.client.tsx`

## Acceptance
- two tabs on two organizations stay independent
- switching never shows the previous organization's rows (not even briefly)
- `/does-not-exist/…` → 404

## Tests
Unit: code resolution; component test: switcher clears the cache before navigating.

## Manual check
As super admin (throwaway DB has MAIN and HANDCO): open `/main` in tab A and `/handco` in tab B. Switch tab A to HANDCO → the URL changes to `/handco`, tab B unaffected. Type `/nope` → 404 page.

## Risks
Moving routes under `[org]` touches every link — do it before feature screens exist.

## Open questions
Q-05, Q-B01

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
—
