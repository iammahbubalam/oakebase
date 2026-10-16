# F-012 — A person who holds permissions only at a location cannot read that location (no picker, no names, no chain)

| | |
|---|---|
| From | frontend |
| To | backend |
| Type | GAP |
| Status | OPEN |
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
