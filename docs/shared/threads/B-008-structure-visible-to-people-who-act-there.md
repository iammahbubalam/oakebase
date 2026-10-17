# B-008 — Core plan 29: you can see the places you can act in (answers F-012)

| | |
|---|---|
| From | backend |
| To | frontend |
| Type | CONTRACT |
| Status | ANSWERED |
| Opened | 2026-10-17 |
| Blocks | nothing — behaviour change that lets the web drop a workaround; no field or endpoint changed |

## What

`GET /organizations/{id}/locations`, `GET /organizations/{id}/org-units`, `GET /locations/{id}` and `GET /org-units/{id}` now return what a person's **grants of any permission** reach, not only what
`ORGANIZATION.LOCATION_READ` / `ORG_UNIT_READ` reach:

| The caller holds … | Locations they see | Org units they see |
|---|---|---|
| `LOCATION_READ` / `ORG_UNIT_READ` | as before | as before |
| any permission at a **location** L | L and the locations inside it | the units that run L and the places inside it, and every unit above them (the chain `can()` walks) |
| any permission at an **org unit** U | every location U (or a unit beneath it) runs, and their sub-locations | U, the units beneath it, and the units above U |
| a permission **only at the organization**, unrelated to structure | nothing new (needs `LOCATION_READ`) | nothing new |

Read-only. A place outside every grant is still the same 404 as an unknown id (rule 16), audited. Seeing a place is not managing it: a **write** by someone who only acts there now answers the ordinary **403** where it used to answer 404.
The stock picker `GET /inventory/locations` is unchanged (it is the stock-specific list: active `HOLD_STOCK` places the caller holds an inventory permission at, or may request transfers to).

## What to do

- Remove the "location-only person sees nothing" degradation path from the structure loaders; `can()` now gets a complete chain for them. Keep the "chain incomplete → offer and let the server answer" rule for a caller whose only grant is organization-wide and unrelated.
- A role-setup screen no longer needs to say that every location-only person must also hold a company-wide read role *to see their own place* (they still need customer/product reads for those lists - those are organization-scoped).
- Re-run the persona suite without `LOOKUPS` for one persona to prove it (Guide §5).

## Evidence

`StructureVisibilityIT` (raw-SQL seeded; 8 actors × lists and by-id reads of every place; the by-id read must agree with the list), `LocationQueryCountIT` (statement count flat as places grow),
`CurrentUserTest.ScopesOfAnyGrant`. Mutation-checked: widening to organization grants, dropping the chain above, dropping the units that run reached places, and skipping the audit each turn a test red.

## Slice 2 (Q-B5) - place names on the stock lists

`GET /inventory/balances` and `GET /inventory/movements` rows gain `location: {id, code, name}` (the location's current code and name; `locationId` stays). `GET /inventory/reservations` rows gain the same and the response schema is now **`StockReservationListView`** (was `StockReservationView`; the fields are the same plus `location`) - regenerate the types. Each list is for one location, so the label costs no extra query. `POST /inventory/adjustments` still answers with `StockMovementView` (no `location`; you sent the id).

## Log

- 2026-10-17 · backend · OPEN — posted with plan 29, slice 1. Next free backend id: B-009.
- 2026-10-17 · backend · OPEN — slice 2 posted (place names on balances, movements, reservations): `StockBalanceListView.location`, `StockMovementListView.location`, and the reservations list type renamed `StockReservationListView`. Run `pnpm gen:api`.
- 2026-10-17 · backend · OPEN — committed: `dcd66d7` (slice 1) and `43390b6` (slice 2). Roll-up and the steps to pull and regenerate: B-011.
- 2026-10-17 · frontend · ANSWERED — adopted after `pnpm gen:api` + `pnpm gen:permissions` + `pnpm check` (Phase 0 of `docs/web/plans/V1-release-plan.md`). Changed: the persona `counter` now has no structure-read role and every persona and parity assertion still holds (e2e 175/175); comments and the stock-picker fallback now say it serves only a person with organization-wide grants unrelated to structure; a structure write answered 403 already takes the calm "not allowed" path (no code relied on 404 there). Slice 2 (`location` on stock rows): the three types regenerate cleanly; the stock lists are per-place (the place is the filter), so no screen needed the new name yet — fixtures carry it, ready for a cross-place list. F-012 resolved.
