# W-035 — Company details (organization) and first-run prompt

> **G3 note (2026-10-16):** the branch / warehouse / stock-point vocabulary and the branch-or-warehouse permission scopes on this page describe the model **before** core plans 25–28. The app now speaks **locations, org units and scoped access** — see `plans/G3-locations-and-scoped-access.md` and `architecture/auth-and-permissions.md`. This page is kept as history; do not follow its place or permission wording.

## Status
REVIEW — built and checked; waiting for the owner's hand check

## System
Feature modules

## Objective
View and edit the organization's details; guide the first admin to replace the seeded "Main Organization".

## Context
Migration V3 seeds `MAIN` "Main Organization"; the admin is meant to rename it through the API. Every new organization already has a chart of accounts and fiscal year (core plan 18b) — no setup step.

## Scope
- organization detail page (name, legal name, BIN, base currency, fiscal year start month, timezone, status)
- edit form (`If-Match`)
- first-run banner per Q-08 (W-025 shows it; this task is where it leads)
- super admin: create organization (optional, per Q-06)

## Non-goals
- archiving the only organization
- multi-currency (deferred)

## Depends on
W-023, W-017, W-013.

## Backend endpoints
- `GET /api/v1/organizations/{id}` → 200 `OrganizationView` — ORGANIZATION.READ (filters) @ organization
- `PUT /api/v1/organizations/{id}` → 200 `OrganizationView` — ORGANIZATION.MANAGE @ organization — `If-Match` **required**
- `POST /api/v1/organizations` → 201 `OrganizationView` — super admin — `Idempotency-Key` optional
- `POST /api/v1/organizations/{id}/archive` → 200 `OrganizationView` — ORGANIZATION.MANAGE @ organization
- `POST /api/v1/organizations/{id}/activate` → 200 `OrganizationView` — ORGANIZATION.MANAGE @ organization

## Business rules
`code` is immutable (not in `UpdateOrganizationRequest`); `fiscalYearStartMonth` defaults to 7; `timezone` must be a valid zone; archive refused while it has active branches/warehouses (`ORGANIZATION.HAS_ACTIVE_BRANCHES`/`…WAREHOUSES`). Creating an organization is super-admin only.

## Server / client
Pattern *Detail* (`ui-ux-patterns.md` §2): server page; action buttons are client leaves. Form as in *Form*.

## Data flow
Door 1 for reads (hydrated where interactive); door 3 for writes via W-013 — master-data `PUT` sends `If-Match: "<version>"`; creates send an optional `Idempotency-Key` per intent (accepted since core plan 19e), so a retried create replays instead of failing with `…CODE_TAKEN`. Invalidate the feature's list and detail keys; `router.refresh()` for server-rendered parts.

## States
loading · empty · error (describe + correlation id + retry) · success · refreshing · no-permission (`ui-ux-patterns.md`).

## Security
Organization id from the resolved route, never a form field; buttons hidden by `can()`, the backend decides.

## Performance
Within the page-type budget (`performance.md`); loaders in parallel.

## Accessibility
Labels on every input, errors announced, commands reachable by keyboard, dialogs trap focus.

## Files
- add `src/app/(app)/[org]/organization/page.tsx`, `…/edit/page.tsx`
- add `src/features/organization/**`

## Acceptance
- rename MAIN → banner disappears
- stale edit → 412 banner
- invalid timezone → field error

## Tests
Unit: mapper; component: timezone select values; field errors.

## Manual check
Open *Organization* → *Edit* → name "Rahman Dairy Ltd", timezone Asia/Dhaka → *Save* → header shows the new name; home banner gone.

## Risks
Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions
Q-08 → decided, ADR-015

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
2026-10-04. `features/organization/company/**`, route `/[org]/organization`: company details (code,
legal name, BIN, base currency, fiscal-year start, timezone, status) and links to branches and
warehouses (by permission). Edit in a dialog with `If-Match`: name, legal name, BIN, fiscal-year
month, timezone (every IANA zone the browser knows; the current one always kept). Code and base
currency are read-only (not in `UpdateOrganizationRequest`; multi-currency deferred). After saving the
page refreshes, so the shell's switcher shows the new name. Users without `ORGANIZATION.READ` still get
the branch/warehouse links. **Not built:** super-admin "create organization" and archiving the
organization (optional / non-goal) — the e2e helper creates organizations through the API.
Checked by `e2e/organization.spec.ts`.
