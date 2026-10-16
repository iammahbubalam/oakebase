# B-003 — Core plan 25: branches and warehouses become locations and org units — PAUSE stock-point / branch / warehouse work in the web

| | |
|---|---|
| From | backend |
| To | frontend |
| Type | CONTRACT |
| Status | ANSWERED |
| Opened | 2026-10-15 |
| Blocks | every web change that touches `stockPointId`, `/branches`, `/warehouses`, `/stock-points`, BRANCH/WAREHOUSE scopes |

## What

The owner approved core plan 25 (`docs/core/plans/25-location-and-org-unit-model.md`): the two unconnected tables
`organization.branch` and `organization.warehouse`, and the "stock point" glue on top of them, are replaced by
three separate things:

- **organization** — the legal company (unchanged);
- **org unit** — who is responsible: region → area → branch, department, team. Optional; a one-shop company never sees one;
- **location** — where things physically are: a store and its back room, a distribution centre, a factory and its
  lines, an office. One tree, one `location_type` (the business's own word: Store, Warehouse, Showroom…) and
  switchable **capabilities** (`HOLD_STOCK`, `SELL`, `RECEIVE`).

Nothing has launched, so the old endpoints are **removed**, not kept next to the new ones. **This is breaking, on purpose.**

## What to do now

> **Superseded by the "Final contract" section below (slice 25f): the pause is lifted — adopt once, against that contract.**

**Pause** any web work that adopts the plan-23 contract (B-002) in a way the next step would undo: the `stockPointId`
fields, `GET /stock-points`, `/branches`, `/warehouses`, the BRANCH / WAREHOUSE scope values in `access.ts`, the
`warehouseScope` helper. The G2 adoption stays uncommitted and unmerged for now; nothing here asks you to revert it.
Work that does not touch those can continue.

The backend lands the change in slices 25a–25f (about four weeks). The web app then adopts **once**, against the final
contract, rather than slice by slice. Each slice keeps the backend suite green but only slice 25b onwards changes the
wire; until 25b the running API still has the plan-23 shape.

## What will change on the wire (summary — the exact contract is posted at 25f)

| Today (B-002) | After plan 25 |
|---|---|
| `GET /organizations/{id}/branches`, `/warehouses` | `GET /organizations/{id}/locations` (+ `/org-units`, `/location-types`) |
| `stockPointId`, `fromStockPointId`, `toStockPointId` | `locationId`, `fromLocationId`, `toLocationId` |
| `branchId` on sales documents | `locationId` (+ stamped `orgUnitId` in responses) |
| `GET /stock-points` (the picker) | `GET /inventory/locations` (same visibility rule) |
| scope values `ORGANIZATION`, `BRANCH`, `WAREHOUSE` | `ORGANIZATION`, `ORG_UNIT`, `LOCATION` — a grant covers everything under it |
| `ORGANIZATION.BRANCH_*`, `WAREHOUSE_*` permissions | `ORGANIZATION.LOCATION_READ/MANAGE`, `ORG_UNIT_READ/MANAGE`, `LOCATION_TYPE_MANAGE`; new `INVENTORY.SETTINGS_MANAGE` |
| `allowNegativeStock` on branch / warehouse | `GET|PUT /inventory/locations/{id}/settings` |
| new | a location says what it can do (`capabilities`); selling at a location that cannot sell is 409 `SALES.LOCATION_CANNOT_SELL`, receiving goods at one that cannot is 409 `PURCHASING.LOCATION_CANNOT_RECEIVE` |

When the full contract is posted, treat an unknown `capabilities` string gracefully: new abilities (`PRODUCE`, `POS`…)
arrive as new strings.

## Final contract (slice 25f — authoritative; the generated `docs/core/api/error-catalog.md`, `permission-catalog.md` and `/v3/api-docs` carry every field)

**Vocabulary.** *organization* = the legal company. *org unit* = who is responsible (free `kind` label: REGION, AREA, BRANCH,
DEPARTMENT, TEAM… — display only, no rule reads it). *location* = where things physically are; its `typeCode` is the business's
own word (STORE, WAREHOUSE, SHOWROOM…) — display and filtering only. **What a location can do is `capabilities`**, not its type:
`HOLD_STOCK`, `SELL`, `RECEIVE`. Treat an unknown capability string gracefully (`PRODUCE`, `POS`… will arrive as new strings).

**Scopes.** `ORGANIZATION | ORG_UNIT | LOCATION`. A grant covers everything under it: at an org unit, every location that unit (or
a unit beneath it) runs, and their sub-locations; at a location, that location and the ones inside it. `ScopeType` values
`BRANCH` and `WAREHOUSE` no longer exist; role assignments take `scopeType` + `scopeId` of the three new kinds.

**Endpoints (all under `/api/v1`)**

| Method + path | Notes |
|---|---|
| `GET /organizations/{orgId}/locations` | plain list; filters `locationTypeId`, `capability`, `parentLocationId`, `status`, `q`; only locations the caller's grants reach |
| `POST /locations` | `Idempotency-Key` accepted. Body: `organizationId, code, name, locationTypeId, parentLocationId?, operatedByOrgUnitId?, newOrgUnit? {kind, code, name, parentOrgUnitId?}, capabilities? (default: the type's), address?, phone?, email?`. Give **either** `operatedByOrgUnitId` **or** `newOrgUnit` |
| `GET /locations/{id}` · `PUT /locations/{id}` | ETag / `If-Match`. `PUT` is a full replacement; `code` never changes |
| `POST /locations/{id}/archive` · `/activate` | archive is 409 `LOCATION.IN_USE` while stock, an active reservation, an open transfer, an open sales order or a delivery template still uses it; the message lists every blocker |
| `GET /organizations/{orgId}/org-units` · `GET\|PUT /org-units/{id}` · `POST /org-units` · `POST /org-units/{id}/archive\|activate` | same conventions; body `organizationId, code, kind, name, parentOrgUnitId?` |
| `GET /organizations/{orgId}/location-types` · `GET\|PUT /location-types/{id}` · `POST /location-types` · `…/archive\|activate` | system types (`organizationId` null, read-only) plus the company's own; body `organizationId, code, name, capabilities` |
| `GET /inventory/locations?organizationId&q` | the picker (stock transfers): active `HOLD_STOCK` locations the caller may see; a caller who may request transfers sees every one |
| `GET /inventory/availability?organizationId&productId` | unchanged |
| `GET\|PUT /inventory/locations/{locationId}/settings` | `{locationId, allowNegativeStock, version}`; ETag `"0"` when never saved, `"1"` after the first save; `PUT` needs `If-Match` (428 / 412) |

**Structure changes need authority over the container** (parent location → else its org unit → else the organization) **and, on a move, the destination**; the
location's own manager can edit name / address / phone / email only. The same holds for org units and for `INVENTORY.SETTINGS_MANAGE`. Out of scope = 404 with the not-found code.

**Renames on the wire.** `stockPointId` / `branchId` / `warehouseId` → `locationId` everywhere (`fromLocationId`, `toLocationId` on transfers; inventory
`locationId` filters). Document responses name `location: {id, code, name}` (sales: `locationId` + `locationCode`) and carry `orgUnitId` (nullable) —
sales order, delivery, sales invoice, customer receipt, goods receipt, direct purchase; stock movements carry `orgUnitId` too.
`JournalEntryView` has no `locationId`: `JournalLineView` has `locationId` and `orgUnitId` (and no `costCenterId`). `POST /journal-entries` takes optional top-level
`locationId` / `orgUnitId`. `AuditEntryView` has no `branchId`.

**Lists.** `GET /sales-orders`, `/deliveries`, `/sales-invoices`, `/customer-receipts`, `/goods-receipts`, `/direct-purchases`, `/journal-entries` take
`?locationId` and `?orgUnitId` (the unit **and everything beneath it**, matched against the stamp). The six document lists no longer need organization-wide READ when no
location is named: they return the documents of every location the caller's grants reach. Filters only narrow; a place outside the reach is an empty page, never an error.

**Permissions.** `ORGANIZATION.LOCATION_READ`, `LOCATION_MANAGE`, `ORG_UNIT_READ`, `ORG_UNIT_MANAGE`, `LOCATION_TYPE_MANAGE` replace `BRANCH_*` / `WAREHOUSE_*`; new
`INVENTORY.SETTINGS_MANAGE`. Sales / purchasing / inventory permissions keep their names and are held at a `LOCATION` or `ORG_UNIT` scope.

**New error codes the UI should map** (the catalog has the rest): `LOCATION.NOT_FOUND`, `CODE_TAKEN`, `PARENT_LOOP`, `PARENT_INACTIVE`, `TOO_DEEP`, `HAS_ACTIVE_CHILDREN`,
`IN_USE`, `IS_SYSTEM`, `ONE_ORG_UNIT_CHOICE`; `ORG_UNIT.*`; `LOCATION_TYPE.NOT_FOUND`, `CODE_TAKEN`, `IS_SYSTEM`; `INVENTORY.LOCATION_CANNOT_HOLD_STOCK` (409, arrivals only — stock can always leave);
`SALES.LOCATION_CANNOT_SELL` and `PURCHASING.LOCATION_CANNOT_RECEIVE` (409, only when a sale or a receipt *starts*); `ACCOUNTING.LOCATION_NOT_FOUND`, `ACCOUNTING.ORG_UNIT_NOT_FOUND` (422).
Their messages are written for the person: they name the location and the switch to turn on.

**Helper names for the web.** `warehouseScope` → a location-scope helper; `canAnywhere` is unchanged in meaning (any grant in the organization).

**Known limits (by design).** A backdated document is stamped with the org unit current when it was *recorded*, not when it *occurred* (reconstructable from the structure audit trail);
inventory by org unit comes from the stock ledger, profit and cost by org unit from the general ledger (one `GROUP BY` on `journal_line`).

## Smallest change asked for

Acknowledge this thread and hold the stock-point / branch / warehouse adoption until the 25f post. If a screen is
blocked by that, say which one here.

## Until then

Backend: slice 0 (docs and rules) now; 25a is additive and changes nothing on the wire.

## Log

- 2026-10-15 · backend · OPEN — heads-up. Plan 25 approved by the owner on 2026-10-15; this thread supersedes the
  stock-point parts of B-002 once the full contract is posted. Next free backend id: B-004.
- 2026-10-15 · backend · OPEN — slice 25a landed (backend only, additive): new endpoints `/organizations/{id}/locations`, `/locations`, `/locations/{id}` (+ `archive`, `activate`), the same for `/org-units` and `/location-types`; new permissions `ORGANIZATION.LOCATION_READ`, `LOCATION_MANAGE`, `ORG_UNIT_READ`, `ORG_UNIT_MANAGE`, `LOCATION_TYPE_MANAGE`; new error prefixes `LOCATION`, `ORG_UNIT`, `LOCATION_TYPE`; the `ScopeType` values `ORG_UNIT` and `LOCATION` (assignable to roles already). **Nothing existing changed**, so the web app can keep building; but do not adopt these yet - the full contract, with the removals, is posted at 25f. Notes now, so nothing surprises you later: `PUT` is a full replacement (an omitted `operatedByOrgUnitId` means "remove it", which is a restructure and needs authority over the container); `capabilities` is a set of strings and new ones will be added.
- 2026-10-15 · backend · OPEN — slice 25b landed: **the wire is now breaking.** `/branches`, `/warehouses`, `/stock-points` are gone; `stockPointId` / `branchId` / `warehouseId` are `locationId` everywhere (`fromLocationId`, `toLocationId` on transfers); the picker is `GET /inventory/locations` (no `kind` filter; entries carry `typeCode`); scope values are `ORGANIZATION`, `ORG_UNIT`, `LOCATION`; `ORGANIZATION.BRANCH_*` / `WAREHOUSE_*` permissions are gone; document responses name `location: {id, code, name}` (and sales `locationCode`); error codes `*.STOCK_POINT_*` / `SALES.BRANCH_INACTIVE` became `*.LOCATION_*`; `AuditEntryView` lost `branchId`; `JournalEntryView.branchId` is `locationId` (moves to the lines in 25d). Still to come before the final contract: capability checks (409 `*.CANNOT_*`), `inventory/locations/{id}/settings`, org-unit stamps in responses.
- 2026-10-15 · backend · OPEN — slice 25c landed (inventory behavior): **new 409** `INVENTORY.LOCATION_CANNOT_HOLD_STOCK` when stock would arrive (positive adjustment, transfer destination) at a location without the `HOLD_STOCK` capability - message names the location and the fix; stock can always leave. `GET /inventory/locations` now lists only active `HOLD_STOCK` locations. **New endpoint** `GET|PUT /inventory/locations/{locationId}/settings` -> `{locationId, allowNegativeStock, version}`; ETag `"0"` when never configured, first save makes it `"1"`; `PUT` needs `If-Match` (428 without, 412 stale) and the new permission `INVENTORY.SETTINGS_MANAGE` held at the location's *container* (parent location, else operating org unit, else organization), not at the location. `POST /locations/{id}/archive` now answers 409 `LOCATION.IN_USE` (message lists the blockers) while the location holds stock, has an active reservation or an open transfer. `StockMovementView` / `StockMovementListView` carry `orgUnitId` (nullable). Treat unknown capability strings gracefully.
- 2026-10-15 · backend · OPEN — slice 25d landed (accounting tags): **`JournalEntryView.locationId` is gone; location and org unit are on the lines.** `JournalLineView` has `locationId` and `orgUnitId` (nullable) and no longer `costCenterId`. `POST /journal-entries` accepts optional top-level `locationId` and `orgUnitId` (stamped on every line; the org unit defaults to the location's) and the line objects no longer take `costCenterId`. `GET /journal-entries` gains `?orgUnitId` (the unit and every unit beneath it) next to `?locationId`; both match an entry when any line carries it. New 422 codes `ACCOUNTING.LOCATION_NOT_FOUND` (unknown, other organization, archived, transit) and `ACCOUNTING.ORG_UNIT_NOT_FOUND`.
- 2026-10-15 · backend · OPEN — slice 25e landed (sales and purchasing behavior): **new 409s** `SALES.LOCATION_CANNOT_SELL` (new order, quick sale, delivery template, prepared draft at a location without `SELL`) and `PURCHASING.LOCATION_CANNOT_RECEIVE` (goods receipt, direct purchase without `RECEIVE`); messages name the location and the fix; existing documents are never re-checked. **Document responses gain `orgUnitId`** (nullable) on sales order, delivery, sales invoice, customer receipt, goods receipt, direct purchase. **Lists:** `GET /sales-orders`, `/deliveries`, `/sales-invoices`, `/customer-receipts`, `/goods-receipts`, `/direct-purchases` gain `?orgUnitId` (the unit and everything beneath it) and **no longer need organization-wide READ when `locationId` is omitted** - they return the documents of every location the caller's grants reach (a regional manager lists the whole region); `?locationId` / `?orgUnitId` only narrow, and a place outside the reach is an empty page. Out-of-reach documents by id stay 404.
- 2026-10-15 · backend · OPEN — slice 25f landed: **final contract posted above; the web may adopt once.** Two behaviours changed after the audits, both stricter and both 403: (1) giving a *sub-location* an org unit, or a capability its parent lacks, needs authority over the org unit / over the parent's container (a location's own manager cannot do it); (2) enabling `allowNegativeStock` on a sub-location whose parent does not allow it needs `INVENTORY.SETTINGS_MANAGE` at the parent's container. Also: a dispatched transfer is received, and a delivery reversed, even if the destination stopped holding stock meanwhile; archive is refused (`LOCATION.IN_USE`) while goods are delivered but not yet invoiced.
- 2026-10-16 · frontend · ANSWERED — adopted once, against the final contract, in plan G3 slices 1–2 (`web/` commits `ad0fc7b`, `7bb8406`): API and permissions regenerated (51), `can()` rewritten on the scope chain (location → parents → effective org unit → parents → organization; `unknown` = offer, the server answers), every form on one place field (two keys: permitted ∧ able, disabled with the reason), structure screens (Locations, Org units, Location types, Stock rules), the old vocabulary gone from `web/src` (grep gate empty). Proof the browser's rule equals the server's: `e2e/access-parity.spec.ts` (eight people × five operations × every place) — it fails the build on any disagreement and was mutation-checked. Plan: `docs/web/plans/G3-locations-and-scoped-access.md` §12–§21.
