# W-010 — Current user on the server, permission constants and can(permission, scope)

> **G3 note (2026-10-16):** the branch / warehouse / stock-point vocabulary and the branch-or-warehouse permission scopes on this page describe the model **before** core plans 25–28. The app now speaks **locations, org units and scoped access** — see `plans/G3-locations-and-scoped-access.md` and `architecture/auth-and-permissions.md`. This page is kept as history; do not follow its place or permission wording.

## Status
REVIEW — built and checked; waiting for the owner's hand check

## System
Auth & authorization

## Objective
Know who is signed in and what they may do, on the server, once per request — with scope-aware checks and typo-proof permission codes.

## Context
Today `/me` is fetched in the browser and `can()` ignores scope (`workspace.tsx:63`), which the backend documents as wrong for buttons.

## Scope
- `data/session/get-session.ts`: `React.cache(() => serverApi.GET("/api/v1/me"))`, returns a minimal `Session`
- `domain/permissions.ts`: constants generated from `docs/core/api/permission-catalog.md` by a small script (`pnpm gen:permissions`) + drift check
- `domain/access.ts`: `can(session, permission, scope)` with the backend's hierarchy (org covers branches & warehouses; branch/warehouse only themselves; super admin all)
- `canAnywhere(session, permission, org)` for menus

## Non-goals
- organization selection (W-011)
- UI

## Depends on
W-007.

## Backend endpoints
`GET /api/v1/me` (signed in).

## Business rules
`superAdmin` → every check passes and `grants` is empty (`MeView` javadoc). Flat `permissions` is scope-blind; use `grants` for buttons.

## Server / client
`getSession` is server-only; `can` is pure (usable anywhere).

## Data flow
`getSession()` is the first await of every signed-in page, de-duplicated per request.

## States
n/a.

## Security
The frontend only hides; the backend enforces (rule F3).

## Performance
One `/me` per request regardless of how many components ask.

## Accessibility
n/a.

## Files
- add `src/data/session/get-session.ts`, `src/domain/access.ts`, `src/domain/permissions.ts` (generated), `scripts/gen-permissions.mjs` (+ tests)
- change `package.json` scripts

## Acceptance
- `can()` passes a table test of every hierarchy case
- a permission typo is a type error
- `gen:permissions --check` fails when the catalog changes

## Tests
Unit: `can()` table (super admin, org grant, branch grant vs warehouse, other org, no grant); generator drift.

## Manual check
`pnpm test src/domain` → all pass. Then, after W-023: sign in as a user with a single warehouse grant (created via the Users screen or SQL on the throwaway DB) → menus show only that area.

## Risks
Backend adds a permission → drift check fails until regenerated (intended).

## Open questions
none — `/me` now carries `organization {id, code, name}` (core plan 19, Q-B01 closed).

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
2026-09-28. `data/session/get-session.ts`: `getSession()` (`React.cache`, `null` on 401) and
`requireSession()` (redirects). The session keeps `grants` and drops the scope-blind `permissions`
list. Permission codes are generated into **`src/generated/permissions.ts`** (not
`domain/permissions.ts`: generated files live in `generated/`, folder-structure.md) by
`pnpm gen:permissions`, with `--check` in `pnpm check`; 46 codes. `domain/access.ts`: `can()`
mirrors `AuthorizationServiceImpl` + the organization scope hierarchy — verified in the backend
code that a branch grant does not cover warehouses — and `canAnywhere()` for menus. Manifests'
`permission` is typed (all valid). The home page is server-rendered from the session;
`features/registry.ts` gained `visibleMenu(session, organizationId)`.
