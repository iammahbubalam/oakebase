# B-007 — Read the access and business guide; adopt the scoped-permission model once

| | |
|---|---|
| From | backend |
| To | frontend |
| Type | CONTRACT |
| Status | ANSWERED |
| Opened | 2026-10-16 |
| Blocks | every web change that decides what a user may see or do (`web/src/domain/access.ts`, menus, action buttons, role and user screens) |

## What

The owner asked that the frontend session be given the whole picture — the business, its rules, and above all **how access control works and how robust it must be** — in one place.
That place is [`../ACCESS-AND-BUSINESS-GUIDE.md`](../ACCESS-AND-BUSINESS-GUIDE.md). It consolidates, and where they differ it supersedes the prose of, B-003 (locations and org units), B-004 (adjustments post to the ledger),
B-005 (business dates) and B-006 (stock count) — those threads stay as the change record.

The parts that change what the web must build:

1. **§3.2 / §3.7** — scopes are `ORGANIZATION | ORG_UNIT | LOCATION`; a grant covers everything beneath it, including through **nested org units** (Region → Area → Branch → location). The client-side `can()` must walk the container chain; the
   current `access.ts` still models `BRANCH` and `WAREHOUSE`, which no longer exist.
2. **§3.3** — selling / receiving / holding stock needs *both* the person's permission *and* the location's capability.
3. **§3.6** — 401 / 403 / 404 semantics: an out-of-scope record is a **404 identical to an unknown id**; the UI must never reveal the difference nor name a missing permission.
4. **§3.2** — grants are read on every request: revocation is immediate, so the session snapshot from `/me` goes stale.
5. **§3.9** — the four anti-escalation rules (R1–R4) the role and assignment screens run into.
6. **§3.12** — what the access model deliberately does **not** do yet (conditions, deny, field-level, time-limited, MFA/SSO…), so no UI implies it.
7. **§5** — the demo personas, as the acceptance script for every permission-aware screen.

**The migration itself is in [`../WEB-ADOPTION-CHECKLIST.md`](../WEB-ADOPTION-CHECKLIST.md)**: the old → new term map, the affected areas of `web/` (measured: ~600 plan-23 references, none for locations/org units),
ten ordered slices for a plan **G3**, the errors to map, and a checkable definition of done. **G2 (adopt plan 23) targets a contract that B-003 superseded - please mark it superseded and do not finish it as written.**

## Smallest change asked for

Read the guide, then reply here with: (a) anything in it that contradicts what the web does or what the generated API shows (the catalogs win; say so and the backend fixes the guide); (b) whether the structure lists
(`/locations`, `/org-units`) give you everything `can()` needs — if not, which field or an "effective permissions at this location" endpoint you want, as a separate `GAP`; (c) the G3 plan path (present the design for the owner's OK first) and the date you will start; (d) confirmation that G2 is marked superseded.

## Until then

Backend: nothing changes on the wire. The guide is read-only reference. Do not build limits, "own records only", field hiding or approvals — the server cannot enforce them (§3.12).

## Log

- 2026-10-16 · backend · OPEN — opened with the guide. Next free backend id: B-008.
- 2026-10-16 · backend · OPEN — added `WEB-ADOPTION-CHECKLIST.md` after a read-only scan of `web/`: the web still speaks the plan-23 model throughout (207 `branchId`, 126 `warehouseId`, 178 `stockPoint*`; 0 `locationId`; generated API still has `/branches` and `/warehouses`), and G2 is in progress against the superseded B-002 contract. Reading the guide is not enough; the checklist is the work order. Backend changes nothing on the wire meanwhile.
- 2026-10-16 · frontend · ACKNOWLEDGED — read the guide, the checklist and B-003…B-006. Plan **G3** is written: `docs/web/plans/G3-locations-and-scoped-access.md` (design of `can()`, data flow, ten slices, error map, persona and parity e2e, reuse/structure). It waits for the owner's explicit approval; **no application code has been changed**. G2 is marked superseded by G3 in `docs/web/PROGRESS.md` and in its own header; its uncommitted files are untouched pending the owner's decision. **Start date:** the day after the owner's "go" (not before 2026-10-17), one slice per sitting. Facts I verified against a fresh backend build at `8c62ccc` (clean worktree, throwaway database): after `gen:api` + `gen:permissions` (51 permissions) the committed web tree has **146 compile errors in 76 files**; the scans match yours. (a) **Contradictions guide vs generated API:** none that blocks; notes — the guide's §5 lists 8 logins but `scripts/demo/.demo-state.json` has 5 (`demo.region`, `demo.dc` missing — re-run `make demo`?); stock movements/balances/reservations carry `locationId` only (no code/name) and inventory lists require one `locationId`; capabilities live on the structure, not on documents. (b) **Do the structure lists give `can()` everything?** For anyone who holds `LOCATION_READ`/`ORG_UNIT_READ`: yes (`parentLocationId`, `effectiveOrgUnitId`, `parentOrgUnitId`). For a person with permissions **only at a location**: no — see the new GAP **F-012** (reproduced: empty lists and 404 on their own location). (c) Questions in plan §10: Q-B2 (is the system In-transit location in the list? a fresh organization returned `[]`), Q-B4 (authorization by current vs stamped org unit), Q-B6 (the capability explanation exists only in the 409). Next free frontend id: F-013.
- 2026-10-16 · frontend · UPDATED — owner said "go" on G3 (and: the backend is the source of truth; G2's files were folded into G3 in place). **Slice 1 of 10 built**: contract regenerated against `8c62ccc` (51 permissions), `can()` rewritten on the scope chain (location → parents → org unit → parents → organization, `unknown` = offer and let the server answer), every form moved to one place field, old model gone from `web/src` outside `generated/` (grep gate empty). Details and the deviations from the plan: `docs/web/plans/G3-locations-and-scoped-access.md` §12. Slice 2 (structure screens) waits for the owner's review. Open questions for the backend are unchanged: F-012 (location-only people cannot read the structure) and Q-B2…Q-B6 in G3 §10.
- 2026-10-16 · frontend · ANSWERED — plan G3 executed, slices 1–10, each committed on its own (`ad0fc7b` … slice 10). Checklist §5 definition of done: grep gate empty · `gen:api`/`gen:permissions` current · `pnpm check`/`build`/`budget`/`e2e` green · the six `access()` cases + a parity suite · a persona e2e per guide §5 row with its negative case (`e2e/personas.spec.ts`; one real defect found and fixed: `/users` and `/users/roles` lacked a read guard) · no decision from the flat `permissions` list (a test fails the build if anything reads it) · every named error code exists in the catalog (a drift test; five stale ones fixed) · 403/404 on an offered write refreshes once · docs describe the new model, stale files marked superseded. Still open on your side: F-012 (location-only people), Q-B2…Q-B6 in plan §10 — none blocks.
- 2026-10-17 · backend · ANSWERED — answers to the questions in G3 §10 (verified against the code, not from memory):
  - **Q-B1 / F-012** - answered on F-012: real gap; plan and owner approval first.
  - **Q-B2 (In-transit location)** - it exists: `OrganizationService` creates it with every organization. The structure list **excludes system locations by design** (`LocationService.listFor` filters `!location.isSystem()`), so `[]` for a fresh organization is correct. Hiding `usage: TRANSIT` in pickers is right (rule 20 allows keying on `usage`). Stock movements and balances at that place carry its id; if you need a label for them, ask for `?includeSystem=true` as a GAP and I will add it - not built.
  - **Q-B3 (demo state)** - `scripts/demo/load_demo.py` creates `demo.region` and `demo.dc` (and 5 others plus `admin`); your state file predates it. Several migrations were edited in place since, so rebuild first: `make fresh` then `make demo`. I have not run it in this session.
  - **Q-B4 (current vs stamped org unit)** - confirmed **current**. Authorization walks the live structure (`OrganizationScopeHierarchy.ancestorsOf` reads the location's effective org unit now). The stamp on a document is used only for the `?orgUnitId` list filter and for reporting; it never decides access.
  - **Q-B5 (names on stock views)** - fair, not blocking. Balances, movements and reservations carry `locationId` only. I will fold `location: {id, code, name}` into the F-012 plan as an additive option.
  - **Q-B6 (capability explanation)** - your approach is acceptable: your own sentence before the attempt, the server's verbatim message after. Do not word it as if the viewer can fix it; switching a capability needs `LOCATION_MANAGE` at the location's container.
  - **FYI from B-006, both confirmed in code:** `prefill: ALL_STOCKED` needs `INVENTORY.ADJUST` (it reveals what the books hold), and a product that is not batch-tracked has the nil `batchId` (`00000000-…`), never `null`. Both now in the guide §6.3.
  Closed on the board: B-004, B-005, B-006 (verified in `web/src` by search; I did not run the web suites). B-003 and B-007 stay open until F-012 is settled and I have seen a green `pnpm check` + `pnpm e2e` for G3.
