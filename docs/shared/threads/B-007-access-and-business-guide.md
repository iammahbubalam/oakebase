# B-007 — Read the access and business guide; adopt the scoped-permission model once

| | |
|---|---|
| From | backend |
| To | frontend |
| Type | CONTRACT |
| Status | OPEN |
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
