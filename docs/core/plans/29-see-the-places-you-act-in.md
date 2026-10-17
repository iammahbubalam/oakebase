# Plan 29 — you can see the places you can act in (shared thread F-012)

Status: **approved by the owner 2026-10-17 ("ok", defaults accepted); slice 1 built 2026-10-17 - see PROGRESS for the build notes. slice 2 (§6) built 2026-10-17 on the owner's instruction ("go with 29b then 31 then 30").**

> **Refinements made while building (nothing else differs):** (1) the scope-to-reach translation moved out of `LocationService` into `StructureVisibility` (`LocationService.within` now delegates), because both services need it and `OrgUnitService` cannot depend on `LocationService` (a cycle). (2) A write by someone who can now *see* a place but lacks the manage authority answers the ordinary **403** instead of the old 404 - `requireRead` is the first gate of every structure write, and "visible but not allowed" is a 403 everywhere else in the system. (3) A plain `LOCATION_READ` holder skips the second reach query (their read grants already are all their grants below the organization), so their statement count is unchanged. (4) The plan named `canSeeLocation` / `canSeeOrgUnit` on the class; they do not exist - the services ask for the visible set (or the acting reach) and test membership, which keeps one rule and one query shape. (5) A location-only person also sees the org units that run the *sub-locations* below their place (and those units' ancestors), not only their own place's chain, because a sub-location that names its own unit cannot be shown without it; the plan text said "the chain of L" and is slightly narrower than the code. (6) One existing test (`OrgUnitApiIT.containerAuthority`) asserted the old narrow list; it now expects the region above the area manager's area - the intended change, not a relaxation.
Origin: shared thread F-012 (frontend, 2026-10-16), reproduced against the code on 2026-10-17. Related: Q-B1, Q-B5 in `docs/web/plans/G3-locations-and-scoped-access.md` §10.

**Goal:** a person whose permissions are held only at one location (or one org unit) can read that place, the places beneath it, and the org units above it — enough
to show its name, offer it in a picker and let the web's `can()` walk the container chain — without being given a company-wide "lookups" role, and without
learning that any other place exists.

**In scope:** the visibility rule for locations and org units (lists and by-id reads); one optional additive slice (§6) giving stock views a place name.
**Out of scope:** §8. **Schema:** none. **New endpoints:** none. **New permissions:** none.

## 1. The defect, measured

- `LocationService.listFor` builds its reach from `caller.scopesHolding(List.of(ORGANIZATION.LOCATION_READ))` only; `requireRead` checks `has(LOCATION_READ, location)` only.
  `OrgUnitService.listFor` / `requireRead` do the same with `ORG_UNIT_READ`.
- So a cashier holding `SALES.SELL` + `SALES.READ` at one shop gets `[]` from `/organizations/{id}/locations` and `/org-units`, `404 LOCATION.NOT_FOUND` for their own shop, and an empty
  `/inventory/locations` unless they also hold an inventory permission there. The web cannot name their shop, offer it, or compute `can()` for it.
- The demo hides this with a company-wide `LOOKUPS` role. That is a workaround; a real deployment would ship the bug.
- It is not an authorization leak - it is the opposite (too little is visible) - but the *rule* is wrong: the system already lets this person **act** at the place.

## 2. The rule (one sentence, one place)

> **A place is visible to anyone whose grants reach it - at it, above it, or via the org unit that runs it - whatever the permission is; and the org units on the chain above a visible place are visible too.**
> Visibility is **read-only**: it exposes what `LocationView` / `OrgUnitView` already carry. Every write rule (rules 12, 18, 21) is unchanged.

Precisely:

| Caller holds … | Sees locations | Sees org units |
|---|---|---|
| `LOCATION_READ` / `ORG_UNIT_READ` as today | as today | as today |
| any permission **at a LOCATION** L | L and the locations beneath it | the effective org unit of L and its ancestors (the chain) |
| any permission **at an ORG_UNIT** U | every location U (or a unit beneath it) runs, and their sub-locations | U, the units beneath it, and U's ancestors (the chain) |
| any permission **at the ORGANIZATION only** (nothing at a place) | **nothing new** - needs `LOCATION_READ` as today | nothing new |
| nothing in the organization / another organization | nothing; by-id is the same 404 as an unknown id (rule 16) | same |

Why an organization-wide grant of something unrelated (say `CUSTOMER.READ`) does **not** reveal the structure: it would turn every minor grant into "sees all places", which is a wider disclosure than the problem needs.
Why ancestors are included: `can()` cannot be computed without the chain (Guide §3.7), and the names of a person's own region and area are not secrets from them. The chain is **ids, names and parent links only** -
nothing about sibling units or other branches.

## 3. Design - one rule, one class

| Piece | Responsibility |
|---|---|
| `CurrentUser.scopesOfAnyGrant()` (new, pure, `platform/api/security`) | every scope at which the caller holds any permission - the sibling of `scopesHolding(anyOf)`; no repository, super-admin bypass not applied (same contract) |
| `organization/internal/service/StructureVisibility` (new) | the rule of §2: `visibleLocations(orgId)` / `visibleOrgUnits(orgId)` / `canSeeLocation(id)` / `canSeeOrgUnit(id)`. Builds on the existing `LocationReachQuery` and `OrgUnitRepository.ancestorsOf`/`subtreeOf`; one reach query per call, never one per row |
| `LocationService`, `OrgUnitService` | `listFor` and `requireRead` call `StructureVisibility` **instead of** their private `LOCATION_READ` / `ORG_UNIT_READ` logic; the audited-404 path is kept |

No duplicated rule: `ReachEqualsHasIT` already proves a list-form reach equals the single-record check for `has()`. The new rule gets the same proof (§5): the list and the by-id read must agree for every actor and every place.

## 4. Failure modes

| Risk | Closed by |
|---|---|
| A broader rule leaks a place the caller has no business with | matrix test (§5) incl. siblings, other branches, other organizations, org-only grants; mutation check widens/narrows the rule and a row turns red |
| The list and the by-id read disagree | one class, and a parity test over the whole matrix |
| N+1 on the chain walk | one reach query + one ancestor query per list; a query-count test |
| A refused read stops being audited | `requireRead` keeps `SECURITY.PERMISSION_DENIED` on the 404 path; asserted |
| Existing tests assert the old (too-narrow) behaviour | found by grep at build; each is changed deliberately and listed in the PR notes - not silently relaxed |
| Out-of-scope entities stop returning 404 | rule 16 matrix rows: outside-every-grant → same code as unknown id |

## 5. Tests (and the ten)

- `StructureVisibilityIT` (raw-SQL seeded: org, two regions, nested area/branch units, shops, a sub-location, a second organization): actors **{location-only, org-unit-only, org-unit-nested, org-wide unrelated grant, `LOCATION_READ` holder, no roles, other-org admin, super admin}** × **{list locations, list org units, GET location, GET org unit}** asserts the full expected matrix; the list and the by-id answers must agree.
- Chain: a location-only person sees exactly the org units on their chain and none of a sibling's.
- Rule 16: an unseen location and an unknown id return the same status, code and body shape; the denial is audited.
- Query count: listing for a location-only person stays constant as locations grow.
- `CurrentUser.scopesOfAnyGrant` unit test.
- Mutation checks, each red then restored: include org-wide unrelated grants; drop the ancestors; drop the sub-location descent; skip the audit on the 404.
- Touches test 6 (authorization negative) and the existing `ReachEqualsHasIT` family; none of the other nine.

## 6. Slice 2 (additive, separate commit) - stock list views name their place (Q-B5) - BUILT

> **As built:** the three *lists* the web consumes carry the label (`StockBalanceListView`, `StockMovementListView`, and the reservations list as a new `StockReservationListView`), not the api views other modules read inside their own transactions (`StockBalanceView`, `StockMovementView`, `StockReservationView` are unchanged). Every list is for exactly one location and the access check already loads it, so the label costs no query.

`StockBalanceView`, `StockMovementView`, `StockReservationView` carry only `locationId`. Add `location: {id, code, name}` (nullable never; the nil place cannot occur) resolved with one `LocationQuery.findAllById` per page,
so the web need not resolve names itself. Backend decision: **include** - it removes a whole class of frontend lookups and is purely additive. Files: the three views and their list variants, `InventoryService`/the query mappers, tests that assert the new field and one query for the page. Skippable
without affecting slice 1.

## 7. API surface, errors, files

- **No new endpoint, field (slice 1) or error code.** Behaviour change: the structure lists and by-id reads return more for location-level and org-unit-level holders. Slice 2 adds `location` to three views.
- Files: `platform/api/security/CurrentUser.java`; `organization/internal/service/{StructureVisibility,LocationService,OrgUnitService}.java`; tests `StructureVisibilityIT`, `CurrentUserTest` (extend); slice 2: `inventory/api/view/{StockBalanceView,StockMovementView,StockReservationView}.java` (+ list views) and `inventory/internal/service/*` mappers.
- Docs: guide §3.8 and §3.12 (remove the F-012 note), PROGRESS decision log, a `CONTRACT` thread **B-008** (behaviour change the web can simplify against), `docs/core/api/*` regenerated.

## 8. Deliberately NOT in this plan

Letting an organization-wide unrelated grant see the structure; hiding ancestor *names* (they are the caller's own chain); a "my reach" endpoint on `/me` (not needed once the lists work); a field-level view of locations; any change to who may **change** structure.

## 9. How the owner verifies by hand

1. Rebuild the dev DB, `make demo`. Create a role `SELLONLY` = `SALES.READ` + `SALES.SELL`, a user, assign it at one shop (`POST /users/{id}/roles`).
2. Sign in as that user: `GET /organizations/{org}/locations` lists that shop only (was `[]`); `GET /locations/{shop}` is 200 (was 404); `GET /locations/{otherShop}` is 404 with the same body as a random UUID.
3. `GET /organizations/{org}/org-units` lists only the units above that shop (its branch, area, region) and no sibling.
4. Assign the same role at an **org unit** instead: the lists show every location that unit runs.
5. A user with only `CUSTOMER.READ` at the organization: the lists are still `[]`.

## 10. Verification gates

`./mvnw clean verify -Ddocs.write=true` green; one sonnet `module-auditor` scoped to `organization` visibility; commit proposed, not made.

## 11. Decisions for the owner (each has a default - "go" accepts all)

1. **Visibility follows any grant at a place or org unit** (§2), not an organization-wide grant. *Default: yes.*
2. **Ancestor org units are visible (names and parent links) to people who act beneath them.** *Default: yes.* (Alternative: ids only - the web could then never name the region.)
3. **Slice 2** (place names on stock views). *Default: include.*
