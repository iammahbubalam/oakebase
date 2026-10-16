# W-036 — Branches

> **OBSOLETE — The Branches screen was removed in G3 slice 1; its replacement is Locations (`features/organization/locations`, G3 slice 2).**
>
> **G3 note (2026-10-16):** the branch / warehouse / stock-point vocabulary and the branch-or-warehouse permission scopes on this page describe the model **before** core plans 25–28. The app now speaks **locations, org units and scoped access** — see `plans/G3-locations-and-scoped-access.md` and `architecture/auth-and-permissions.md`. This page is kept as history; do not follow its place or permission wording.

## Status
REVIEW — built and checked; waiting for the owner's hand check

## System
Feature modules

## Objective
List, create, edit, archive and activate branches.

## Context
Documents carry a `branchId`; branch-scoped grants exist.

## Scope
- list (per organization, unpaged — bounded)
- detail/edit
- create
- archive/activate

## Non-goals
- assigning users to branches (W-045)

## Depends on
W-035.

## Backend endpoints
- `GET /api/v1/organizations/{organizationId}/branches` → 200 `array of BranchView` — ORGANIZATION.BRANCH_READ (filters) @ organization or branch
- `GET /api/v1/branches/{id}` → 200 `BranchView` — ORGANIZATION.BRANCH_READ (filters) @ branch
- `POST /api/v1/branches` → 201 `BranchView` — ORGANIZATION.BRANCH_MANAGE @ organization — `Idempotency-Key` optional
- `PUT /api/v1/branches/{id}` → 200 `BranchView` — ORGANIZATION.BRANCH_MANAGE @ branch — `If-Match` **required**
- `POST /api/v1/branches/{id}/archive` → 200 `BranchView` — ORGANIZATION.BRANCH_MANAGE @ branch
- `POST /api/v1/branches/{id}/activate` → 200 `BranchView` — ORGANIZATION.BRANCH_MANAGE @ branch

## Business rules
`BRANCH.CODE_TAKEN`; reads are filtered per branch (a branch-scoped user sees only their branch); archived branches cannot be used on new documents (`SALES.BRANCH_INACTIVE`, `PURCHASING.BRANCH_INACTIVE`).

## Server / client
Pattern *List* (`ui-ux-patterns.md` §1): server page + rows; client load-more footer and any filter control.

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
- add `src/app/(app)/[org]/organization/branches/**`
- change `src/features/organization/**`

## Acceptance
- create → appears in the list
- duplicate code → field error

## Tests
Component: list states; mapper.

## Manual check
*Organization → Branches → New* → code `DHK`, name "Dhaka" → saved. Try `DHK` again → "already used".

## Risks
Re-read the backend controller and request record when starting — this task was planned from the 2026-09-27 spec.

## Open questions
none

## Definition of done
`pnpm check`, `pnpm gen:api:check` and `pnpm build` pass · self-review against `rules.md` · task file, `master-tracker.md`, `PROGRESS.md` (and `decisions.md` if a decision was taken) updated · **the owner has verified it by hand**.

## Completion notes
2026-10-04. `features/organization/branches/**`, route `/[org]/organization/branches`: server-rendered list
(the backend returns all, bounded), create / edit (name, phone, email, address) in a dialog,
archive/activate via `LifecycleButton`. Edit and archive buttons per row only where the user holds
`ORGANIZATION.BRANCH_MANAGE` at that branch or the organization (the backend's own scope). The
address's country is not on the form: an edit keeps the branch's own. `BRANCH.CODE_TAKEN` lands under
*Code*. Checked by `e2e/organization.spec.ts`: create DHK, DHK again refused, edit address, archive,
activate.
