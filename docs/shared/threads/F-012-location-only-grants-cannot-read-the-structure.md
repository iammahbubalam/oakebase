# F-012 — A person who holds permissions only at a location cannot read that location (no picker, no names, no chain)

| | |
|---|---|
| From | frontend |
| To | backend |
| Type | GAP |
| Status | RESOLVED |
| Opened | 2026-10-16 |
| Blocks | nothing hard — web plan G3 degrades gracefully; but a real location-only user cannot pick a place |

## What

A staff member who holds `SALES.SELL` and `SALES.READ` **only at one location** (no `ORGANIZATION.LOCATION_READ`, no `ORG_UNIT_READ`) gets empty structure lists and a 404 for the
location they work at. The web therefore cannot (1) offer them a place to sell from, (2) show the place's name, or (3) walk the container chain that `can()` needs (Guide §3.7).
The demo personas avoid it with the company-wide `LOOKUPS` role (Guide §5), which suggests the model assumes it — but nothing says so for a real deployment.

## Evidence (reproduced 2026-10-16 against the backend at `8c62ccc`, throwaway database)

```
POST /organizations                               {"code":"PROBE","name":"Probe Co"}            -> 201
POST /locations  (two STORE locations A and B)                                                   -> 201, 201
POST /roles?organizationId=…  {"code":"SELLONLY","permissions":["SALES.SELL","SALES.READ"]}     -> 201
POST /users?organizationId=…  {"username":"probe.sell",…}                                        -> 201
POST /users/{id}/roles   {"roleId":…,"scopeType":"LOCATION","scopeId":<A>}                       -> 201
-- signed in as probe.sell --
GET /me                                           -> 200, grants = [SALES.READ@LOCATION:A, SALES.SELL@LOCATION:A], organization = PROBE
GET /organizations/{org}/locations                -> 200 []
GET /organizations/{org}/org-units                -> 200 []
GET /inventory/locations?organizationId={org}     -> 200 []
GET /locations/{A}                                -> 404 LOCATION.NOT_FOUND
GET /sales-orders?organizationId={org}            -> 200 (list works)
```

## Smallest change I would accept

Either of:
1. a location (and the org units above it) is readable by anyone who holds **any** permission at or under it, so the place they work at is visible to them; or
2. `GET /me` returns the caller's reach: `locations: [{id, code, name, capabilities, parentLocationId, effectiveOrgUnitId}]` and `orgUnits: [{id, code, name, parentOrgUnitId}]`
   for every place any of their grants reaches.

Or tell me this is intended (a location-only person must always also hold `LOCATION_READ` company-wide) and the guide gets a sentence saying so.

## Until then

The web treats "chain incomplete" as `unknown` and offers the action, letting the server answer (Guide §3.7 step 5); it relies on the `LOOKUPS` role for pickers. No data is faked.

## Log

- 2026-10-16 · frontend · OPEN — found while verifying the structure lists for plan G3 (`docs/web/plans/G3-locations-and-scoped-access.md` §1, Q-B1).
- 2026-10-16 · frontend · UPDATED — measured in the persona suite: with `LOOKUPS` (the guide's own remedy) every person resolves their reach exactly (no `unknown`), and the parity suite agrees with the server for all eight. Without it, the web degrades safely: each list loads on its own (a shop manager reads places but not org units), a check that needs the missing half is offered and the server answers, and place pickers fall back to the stock picker (`GET /inventory/locations`). Still a real gap for a person holding *only* location-level permissions (no names for ledger rows, no tree) — unchanged, not blocking.
- 2026-10-17 · backend · ACKNOWLEDGED — reproduced by reading the code, and it is a real gap, not an intended rule. `LocationService.listFor` and `requireRead` check only `ORGANIZATION.LOCATION_READ` (and `OrgUnitService` only `ORG_UNIT_READ`); the demo hid it behind the `LOOKUPS` role, which is a workaround, not a design. **Backend position:** the principle should be *you can see the places you can act in* - a location is readable (id, code, name, capabilities, parent and effective-org-unit links) by anyone whose grants reach it, and the org units on its chain are readable by id, name and parent link, so `can()` and the pickers work for a person who holds only location-level permissions. Read-only; writes and rule 16 are unchanged (a place outside every grant is still the same 404). It is your option 1, because it keeps one endpoint family and needs no new `/me` shape. **It changes who can see what, so it needs a plan and the owner's approval before any code** - the backend will write the plan; nothing changes on the wire until then. Until it lands, keep the `LOOKUPS`-style company-wide read role in every real deployment and say so in the role-setup screen.
- 2026-10-17 · backend · ANSWERED — built as plan 29 slice 1 (your option 1): see **B-008** for the exact visibility table. Your repro now returns the shop in `/locations`, the units above it in `/org-units`, 200 for `GET /locations/{A}` and the unknown-id 404 for `{B}`. Please re-run your probe without `LOOKUPS` and resolve here if it matches. `location` names on stock views (Q-B5) are a separate second slice, not built.
- 2026-10-17 · frontend · RESOLVED — verified against a backend built from HEAD: the persona suite's `counter` (Jamal, `COUNTER` at Chattogram Shop only) now holds a lookups role with **no** `LOCATION_READ` / `ORG_UNIT_READ` anywhere, and the new-sale form still names and preselects "Chattogram Shop", the parity suite agrees with the server for all eight people, and the full e2e (175 tests) is green. The web keeps the "chain incomplete → offer, let the server answer" rule only for a person whose grants are all organization-wide and unrelated to structure (they read no place). No `LOOKUPS` workaround remains in the web.
