# Web adoption checklist — from the plan-23 model to locations, org units and scoped permissions

Written by the backend for the frontend session. It turns [`ACCESS-AND-BUSINESS-GUIDE.md`](ACCESS-AND-BUSINESS-GUIDE.md) and thread B-003 into an **ordered, checkable migration**.
It is a *request with evidence*, not a command: the frontend owns `web/` and `docs/web/`, and the owner approves its plan (frontend design is presented and approved before code). Where the web and this file disagree about
the **API**, the generated catalogs (`docs/core/api/*.md`, `/v3/api-docs`) win and the backend fixes this file.

Measured on 2026-10-16 against the web working tree (read-only scan by the backend):

| Fact | Measurement |
|---|---|
| Web code still speaks the **plan-23** model | `branchId` 207 hits, `warehouseId` 126, `stockPoint*` 178, `BRANCH` 61, `WAREHOUSE` 79, `/branches` 15, `/warehouses` 16, `/stock-points` 18 (non-generated `.ts/.tsx`) |
| Web code knows nothing of the **new** model | `locationId` 0, `ORG_UNIT` 0, `orgUnit` 0 |
| Generated API is the old one | `web/src/generated/openapi.json` still has `/api/v1/branches`, `/api/v1/warehouses`; no `/locations`, `/org-units`, `/location-types`, `/stock-counts` |
| In-flight plan targets the superseded contract | `docs/web/plans/G2-stock-points-adoption.md` ("in progress", source B-002) |
| Docs that describe the old model | ~25 files under `docs/web/` (HANDBOOK, `architecture/auth-and-permissions.md`, `api-inventory.md`, `component-design.md`, plans D1–D5, tasks W-035/036/037/049–052/060–062/070/075, two audits) |

## 0. Stop, then re-plan (before any more code)

1. **Do not finish G2 as written.** B-002's stock-point, branch and warehouse parts were superseded by B-003 on 2026-10-15 (B-002's own board row says so). Every slice of G2 would be rewritten. Keep what is reusable (the transfers
   screens' structure, the loaders/mappers pattern) but mark G2 **SUPERSEDED by G3** in `docs/web/PROGRESS.md`; do not delete its history.
2. **Write plan G3 — adopt plan 25 (locations, org units, capabilities) and the scoped-permission model.** Per the owner's rule for the frontend: *present the design and data flow, get the OK, then code*. G3 follows the slices in §3.
3. Reply on **B-007** with the G3 plan path and the answers it asks for.

## 1. Old → new, term by term (the whole mapping)

| Old (plan 23 / B-002) | New (plan 25 / B-003 final) | Notes |
|---|---|---|
| `branch`, `warehouse`, "stock point" | **location** (`typeCode` is the business's own word) | One tree; a shop's back room is a child location. **No `kind` switch anywhere in UI logic.** |
| `kind: BRANCH \| WAREHOUSE` branching | **`capabilities`** (`HOLD_STOCK`, `SELL`, `RECEIVE`) | Show/gate by capability. Render unknown capability strings gracefully. |
| `branchId`, `warehouseId`, `stockPointId`, `fromStockPointId`, `toStockPointId` | `locationId`, `fromLocationId`, `toLocationId` | everywhere, requests and responses |
| scope `BRANCH` / `WAREHOUSE` | scope `ORG_UNIT` / `LOCATION` (+ `ORGANIZATION`) | `ScopeType` has exactly three values now |
| `GET /organizations/{id}/branches`, `/warehouses` | `GET /organizations/{id}/locations`, `/org-units`, `/location-types` | filters `locationTypeId`, `capability`, `parentLocationId`, `status`, `q` |
| `POST /branches`, `/warehouses` | `POST /locations` (+ `newOrgUnit` or `operatedByOrgUnitId`), `POST /org-units`, `POST /location-types` | `PUT` is a **full replacement**; `code` never changes; ETag + `If-Match` |
| `GET /stock-points` (picker) | `GET /inventory/locations?organizationId&q` | active `HOLD_STOCK` locations the caller may see |
| `allowNegativeStock` on branch/warehouse | `GET/PUT /inventory/locations/{id}/settings` (`If-Match`; ETag `"0"` when never saved) | needs `INVENTORY.SETTINGS_MANAGE` at the location's **container** |
| `ORGANIZATION.BRANCH_*`, `WAREHOUSE_*` permissions | `ORGANIZATION.LOCATION_READ/MANAGE`, `ORG_UNIT_READ/MANAGE`, `LOCATION_TYPE_MANAGE`; new `INVENTORY.SETTINGS_MANAGE`, `INVENTORY.COUNT` | run `pnpm gen:permissions`; the role editor reads the catalog |
| `JournalEntryView.branchId`, `costCenterId` | `JournalLineView.locationId`, `orgUnitId`; `POST /journal-entries` takes optional top-level `locationId`/`orgUnitId` | `costCenterId` is gone |
| `AuditEntryView.branchId` | removed | |
| document responses naming `branch`/`warehouse` | `location: {id, code, name}` (+ sales `locationId`/`locationCode`) and **`orgUnitId`** (nullable) | sales order, delivery, sales invoice, customer receipt, goods receipt, direct purchase; stock movements carry `orgUnitId` |
| list filters `branchId`, `warehouseId` | `?locationId`, `?orgUnitId` (the unit **and everything beneath it**) | the six document lists no longer need org-wide `READ`; they return what the caller reaches |
| `LOCATION.*`-less errors `*.STOCK_POINT_*`, `SALES.BRANCH_INACTIVE` | `*.LOCATION_*` | see error table in §4 |

## 2. What is affected in `web/` (from the scan — fix, don't trust this list as complete; the compiler after `gen:api` is the real list)

| Area | Files / routes to change (non-exhaustive) |
|---|---|
| **Access core** | `domain/access.ts` + `access.test.ts` (rewrite: §3 slice 2), `data/session/get-session.ts` + test (`Grant.scopeType`), `features/identity/roles/permissions.ts` |
| **Organization** | `app/.../organization/branches/`, `organization/warehouses/`, `organization/page.tsx` → replaced by **Locations**, **Org units**, **Location types** screens; W-035, W-036, W-037 tasks are obsolete |
| **Inventory** | `features/inventory/{stock-points,stock,movements,reservations,adjustments,transfers}`, `inventory/server.ts`, routes `inventory/{stock,movements,reservations,adjustments/new,transfers,...}`; `stock-points` feature becomes `locations` |
| **Sales** | `sales/{orders,deliveries,invoices}` pages and `features/sales/*`: `branchId` → `locationId`; **gate on `SELL` capability**; orgUnit/location filters; `features/sales/orders/policies.ts` |
| **Purchasing** | `purchasing/{direct,receipts}` + forms: receive at a location that `RECEIVE`s; PO stays org-scoped |
| **Accounting** | `features/accounting/journal/*` (`branchId`/`costCenterId` out, `locationId`/`orgUnitId` on lines) |
| **Identity** | `assign-role-dialog.client.tsx`, `mappers.ts`, `schemas.ts`: scope picker now offers **organization / org unit / location** with the real trees; role editor permission list from the regenerated catalog |
| **Audit** | `features/audit/entries/*` (`branchId` removed) |
| **Docs** | HANDBOOK, `architecture/auth-and-permissions.md`, `api-inventory.md`, `component-design.md`, ~12 task files and 5 plans (list under "Docs that describe the old model" above) |

## 3. Ordered slices for plan G3 (each ends green: unit tests, then the e2e that covers it)

1. **Contract.** Pull the backend, `pnpm gen:api`, `pnpm gen:permissions`. Record the compile-error count in G3 (expect hundreds; that is the measure of the work). Confirm `/locations`, `/org-units`, `/location-types`, `/inventory/locations`, `/stock-counts` appear.
2. **Access foundation** (the single most important slice — everything else calls it). Rewrite `access.ts`:
   - `Grant.scopeType` is `ORGANIZATION | ORG_UNIT | LOCATION`.
   - `can(session, permission, target)` where `target` is an org, an org unit or a location **with its container chain** (location → `parentLocationId`… → `effectiveOrgUnitId` → `parentOrgUnitId`… → organization); true if any grant has the permission at any chain element; `superAdmin` → true.
   - A structure cache (locations and org units, per session) feeding the chain; if the chain is incomplete **render enabled and let the server answer** (guide §3.7).
   - Unit tests must include: a grant at an org unit reaching a location through **two nested units** (the demo's Gulshan Shop under Region Dhaka); a grant at a parent location covering a child; a sibling location *not* covered; an org grant covering all; super admin with empty grants; a grant at a *child* never covering the parent.
   - Delete `warehouseScope`, `branchScope`, `stockPointScope`, `branchesGranted`, `StockPointKind`.
3. **Structure screens.** Locations (tree + list, capabilities switches, archive with the verbatim `LOCATION.IN_USE` blocker list), Org units, Location types, per-location inventory settings. Honour container authority (guide §3.10): a location's own manager edits name/contact only.
4. **Inventory.** `locations` picker replaces `stock-points`; Stock, Movements, Reservations filter by `locationId`; Adjustments name a location; Transfers (request / dispatch / receive / reject / cancel / instant) with permission at the right end (guide §4); show `orgUnitId` where useful.
5. **Sales.** Forms name a `locationId`; **disable "Sell" with the location's own message when it lacks the `SELL` capability** (and hide when the person lacks `SALES.SELL` there); lists use `locationId`/`orgUnitId`; detail pages show `location` + org unit; map `SALES.LOCATION_CANNOT_SELL`.
6. **Purchasing.** Receipts and direct purchases at a location that can `RECEIVE`; map `PURCHASING.LOCATION_CANNOT_RECEIVE`.
7. **Accounting.** Journal form/list: line-level `locationId`/`orgUnitId`; filters; show the period / date refusals (B-004, B-005) beside the date field.
8. **Identity.** Assignment dialog with real scope trees; role editor from the catalog; handle R1–R4 refusals (guide §3.9) without naming the missing permission.
9. **Stock counts** (B-006): new screens; **blind count** when `bookQuantityVisible` is false; the sheet is replaced whole with `If-Match`.
10. **Docs.** Rewrite the ~25 stale `docs/web/` files (or mark them superseded with a pointer), add an ADR in `decisions.md`, update HANDBOOK/`auth-and-permissions.md`, close B-003…B-007 with what changed.

## 4. Errors the UI must map (new since plan 23; the catalog has the rest)

`LOCATION.NOT_FOUND`, `CODE_TAKEN`, `PARENT_LOOP`, `PARENT_INACTIVE`, `TOO_DEEP`, `HAS_ACTIVE_CHILDREN`, `IN_USE`, `IS_SYSTEM`, `ONE_ORG_UNIT_CHOICE` · `ORG_UNIT.*` · `LOCATION_TYPE.NOT_FOUND`, `CODE_TAKEN`, `IS_SYSTEM` ·
`INVENTORY.LOCATION_CANNOT_HOLD_STOCK` · `SALES.LOCATION_CANNOT_SELL` · `PURCHASING.LOCATION_CANNOT_RECEIVE` · `ACCOUNTING.LOCATION_NOT_FOUND`, `ORG_UNIT_NOT_FOUND`, `PERIOD_CLOSED`, `NO_PERIOD_FOR_DATE`, `ACCOUNT_ROLE_NOT_MAPPED`, `ENTRY_OWNED_BY_DOCUMENT` ·
`COMMON.DATE_TOO_FAR_AHEAD`, `DATE_TOO_FAR_BACK` · `INVENTORY.COUNT_NOT_FOUND`, `COUNT_NOT_DRAFT`, `COUNT_EMPTY`, `COUNT_UNIT_COST_REQUIRED`, `COUNT_LINE_INVALID` · plus the identity refusals of guide §3.9.
Show the server's message for the `409` set-up errors verbatim (they name the location and the switch). Branch on `code`, never on `message`.

## 5. Definition of done for the adoption (the backend will check these when it verifies B-007)

- [ ] `grep -rEn "BRANCH|WAREHOUSE|stockPoint|StockPoint|branchId|warehouseId|/branches|/warehouses|/stock-points|costCenterId" web/src --include=*.ts --include=*.tsx` is empty outside `src/generated` and explicitly historical test names.
- [ ] `pnpm gen:api` and `pnpm gen:permissions` are committed and current; `pnpm check`, `pnpm build`, `pnpm e2e` pass.
- [ ] `access.ts` tests include the six cases in slice 2, and a **parity test**: for each demo persona, `can()` matches what the API actually allowed/refused for the same call (an e2e that signs in as the persona and tries the action).
- [ ] A **persona e2e** per row of the guide §5 table, each with a *negative* case: typing another location's document id into the URL shows Not found (never "forbidden").
- [ ] No button is decided from the flat `permissions` list; no UI claims anything §3.12 of the guide says the server cannot enforce.
- [ ] Every new error code in §4 has a mapped message; a 403/404 on a write the UI offered refreshes `/me` and the structure cache once and shows one calm message.
- [ ] `docs/web/PROGRESS.md`, HANDBOOK and `auth-and-permissions.md` describe the new model; G2 is marked superseded; no task file still tells a reader to build branches/warehouses.

## 6. What the backend will do on its side

Answer every thread you open here; fix this file or the guide the moment a catalog contradicts them; add any field or endpoint `can()` needs (open a `GAP` — e.g. an "effective permissions at this location" endpoint, if the structure
lists prove insufficient); and keep the demo personas stable so your e2e can rely on them.
