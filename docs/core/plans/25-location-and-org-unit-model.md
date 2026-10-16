# Plan 25 — the organization model: legal company, org units, locations

Status: **approved by the owner 2026-10-15 (revision 2, after a third-party audit). Built end to end 2026-10-15 (slices 0, 25a–25f) and audited by the four project auditors; see PROGRESS for the audit triage.** Waiting on the owner's hand-checks and the one commit.
Supersedes the branch / warehouse part of plan 23 (two unconnected tables) and its "stock point" glue.
Replaces the first draft of this plan (one `unit` tree, global types, no container authority).

Owner's goal, in his words: *"a generalized ERP where every product supply-chain business fits — a supply-chain
company, a manufacturer, a retail chain like Shwapno, a furniture shop, a software or a real-estate company. This is
the one location I don't want to compromise."* And: *no unnecessary code.*

Pre-launch: every schema change edits the module's own migration in place — **no new `Vn` file** (CLAUDE.md,
Migrations). Local databases are rebuilt by the owner.

---

## 1. Goal

Replace `organization.branch` and `organization.warehouse` (and the "stock point" glue in inventory, sales,
purchasing) with **three separate trees**, so one model serves a distributor, a manufacturer, a retail chain, a
furniture shop, a software company and a real-estate company without a rewrite.

| Tree | Question it answers | Examples | Used for |
|---|---|---|---|
| **Legal** — `organization` | *Whose books?* | "Padma Distribution Ltd" | chart of accounts, fiscal year, numbering |
| **Org units** — `organization.org_unit` | *Who is responsible? Whose profit or cost?* | Region Dhaka → Area Gulshan → Gulshan Branch; Sales dept; Engineering team | permissions (a regional manager sees everything below), profit/cost stamps, approvals |
| **Locations** — `organization.location` | *Where is it physically?* | Gulshan store → back room; Central DC; Savar factory → line 2; Tower B → floor 7 → flat 7C | stock, receiving, selling, production, addresses |

A location is *operated by* an org unit. A small business never sees org units: creating a location can create its org
unit in the same call (`newOrgUnit`). A big chain uses the org-unit tree for regions and areas without touching locations.

## 2. Third-party audit — what changed from the first draft

Audited as principal engineer, data engineer, senior engineer and product designer; every claim checked in code.

| # | Finding | Fix |
|---|---|---|
| 1 | One loop in a tree makes the recursive authorization query hang every request | DB trigger refuses cycles and chains > 32; every recursive query is `UNION` + depth-capped; per-organization advisory lock on structure writes; policy depth 12 |
| 2 | A `LOCATION_MANAGE` holder could move their store under another unit (hiding it) or switch on `SELL` for it | **Container authority** — structure changes need the manage permission at the container and at the destination |
| 3 | Removing `/stock-points` would break transfer requests (a branch asks a warehouse it holds no grant at) | inventory keeps `GET /inventory/locations` with the same requester rule |
| 4 | Append-only `stock_movement` had no org-unit stamp — impossible to add later | `stock_movement.org_unit_id`, stamped by the ledger |
| 5 | "Archive must refuse while stock exists" TODO in `WarehouseService` since Phase 1 would be carried forward | `LocationArchiveGuard` contract, implemented by inventory and sales (a sixth way modules connect — approved with this plan) |
| 6 | `unit` collides with unit of measure | named **org unit** everywhere |
| 7 | Reach set (SQL) and `has()` (Java) are two implementations of one rule | `ReachEqualsHasIT` (randomized), query-count budget |
| 8 | Slice b would leave lying names until c–e | slice b does the switch and every rename atomically |
| 9 | Structure governs authorization but was not audited | audit entries with before/after |
| 10 | Global location types let one company edit another's vocabulary | `location_type.organization_id` nullable (system vs company), the `identity.role` precedent |
| 11 | `unit_type` table for a label no rule reads | dropped; `org_unit.kind` free label |
| 12 | Backdated documents get the current org unit | documented limit; reconstructable from the audit trail |
| 13 | Capability errors must tell the user the fix | messages name the location and the fix |
| 14 | System location could become a journal tag or role scope | refused (`usage <> INTERNAL`) |
| 15 | Sub-locations invite shelf-level locations (cost split per shelf) | guidance: sub-locations are separately managed areas; bins later |
| 16–20 | capability enum evolution · services-only companies · `AGENTS.md` drift · GL inventory by org unit · cost-centre wording | see §10 and §9 |

## 3. In scope / out of scope

**In scope:** the three trees; location types and capabilities; scopes `ORG_UNIT` / `LOCATION` with "everything under";
container authority and structure audit; `LocationReachQuery`; every consumer moved from branch / warehouse / stock
point to location; `org_unit_id` / `location_id` stamps on documents, journal lines and stock movements; per-location
inventory settings; the archive guard; removal of `/branches`, `/warehouses`, `/stock-points`; demo, docs, contract.

**Out of scope:** stock adjustments → general ledger (plan 24 P0, next plan) · bins / WMS · POS · production ·
cost-centre reporting (the tag is carried, reports stay deferred) · ship-from-another-location on sales ·
effective-dated reorganizations · consignment / 3PL-owned stock · virtual customer / supplier / loss locations ·
anything under `web/` or `docs/web/`.

## 4. Rules every module follows

1. **Two keys.** The location must be *able* (capability), then the person must be *allowed* (permission). Sales
   checks `SELL` (new order, quick sale); purchasing `RECEIVE` (goods receipt, direct purchase); inventory
   `HOLD_STOCK` for stock *arriving* (receipt, positive adjustment, transfer destination). Stock can always
   leave. Deliveries, invoices and receipts of an existing order are not re-checked.
2. **Stamp, don't look up.** Documents store `location_id` and `org_unit_id`; `journal_line` and `stock_movement`
   carry both. A reorganization changes the future, never the past. Anything append-only that may need a
   dimension gets it now.
3. **Code never depends on a business-defined type.** `location_type` codes and org-unit `kind` are the business's
   words; a rule keys on a capability or on `location.usage`.
4. **Structure changes need authority over the container**, at the source and the destination, and are audited.
5. **Authorization follows the current tree and the document's `location_id`**; stamps are for reporting only.
6. **Sub-locations are separately managed areas** (back room, cold room, quarantine), not bins or shelves. Moving
   average cost is kept per stock-holding location; bins, when they come, are a warehouse-operations table under a location.
7. **Per-location settings live in the module that uses them** (`inventory.location_setting`). `organization` stays small.

## 5. Schema DDL (`V2__organization.sql`, in place; `branch` and `warehouse` dropped)

```sql
CREATE TABLE organization.location_type (
    id uuid PRIMARY KEY DEFAULT uuidv7(),
    organization_id uuid REFERENCES organization.organization (id),   -- NULL = system type, seeded, read-only
    code varchar(20) NOT NULL, name varchar(100) NOT NULL,           -- 20 = the Code value type's maximum
    status varchar(20) NOT NULL DEFAULT 'ACTIVE', created_at/by, updated_at/by, version bigint);
CREATE UNIQUE INDEX location_type_code_system  ON organization.location_type (code) WHERE organization_id IS NULL;
CREATE UNIQUE INDEX location_type_code_company ON organization.location_type (organization_id, code)
    WHERE organization_id IS NOT NULL;
CREATE TABLE organization.location_type_capability (
    location_type_id uuid NOT NULL REFERENCES organization.location_type (id),
    capability varchar(20) NOT NULL CHECK (capability IN ('HOLD_STOCK', 'SELL', 'RECEIVE')),
    PRIMARY KEY (location_type_id, capability));

CREATE TABLE organization.org_unit (
    id uuid PRIMARY KEY DEFAULT uuidv7(),
    organization_id uuid NOT NULL REFERENCES organization.organization (id),
    parent_org_unit_id uuid,
    kind varchar(30) NOT NULL,                       -- a label: REGION, AREA, BRANCH, DEPARTMENT, TEAM…
    code varchar(20) NOT NULL, name varchar(200) NOT NULL,
    status, created_at/by, updated_at/by, version,
    CONSTRAINT org_unit_code_unique   UNIQUE (organization_id, code),
    CONSTRAINT org_unit_org_id_unique UNIQUE (organization_id, id),
    CONSTRAINT org_unit_parent_same_org FOREIGN KEY (organization_id, parent_org_unit_id)
        REFERENCES organization.org_unit (organization_id, id),
    CONSTRAINT org_unit_not_own_parent CHECK (parent_org_unit_id <> id));

CREATE TABLE organization.location (
    id uuid PRIMARY KEY DEFAULT uuidv7(),
    organization_id uuid NOT NULL REFERENCES organization.organization (id),
    parent_location_id uuid,
    usage varchar(20) NOT NULL DEFAULT 'INTERNAL',   -- INTERNAL | TRANSIT: the only values code depends on
    location_type_id uuid REFERENCES organization.location_type (id),
    operated_by_org_unit_id uuid,
    code varchar(20) NOT NULL, name varchar(200) NOT NULL,        -- code is immutable after create
    address_line1 … address_country, phone, email,
    status, created_at/by, updated_at/by, version,
    CONSTRAINT location_code_unique   UNIQUE (organization_id, code),
    CONSTRAINT location_org_id_unique UNIQUE (organization_id, id),
    CONSTRAINT location_parent_same_org FOREIGN KEY (organization_id, parent_location_id)
        REFERENCES organization.location (organization_id, id),
    CONSTRAINT location_org_unit_same_org FOREIGN KEY (organization_id, operated_by_org_unit_id)
        REFERENCES organization.org_unit (organization_id, id),
    CONSTRAINT location_usage_valid CHECK (usage IN ('INTERNAL', 'TRANSIT')),
    CONSTRAINT location_not_own_parent CHECK (parent_location_id <> id),
    CONSTRAINT location_type_iff_internal CHECK ((usage = 'INTERNAL') = (location_type_id IS NOT NULL)),
    CONSTRAINT location_system_stands_alone CHECK (usage = 'INTERNAL'
        OR (parent_location_id IS NULL AND operated_by_org_unit_id IS NULL)));
CREATE UNIQUE INDEX location_one_system_location_per_usage
    ON organization.location (organization_id, usage) WHERE usage <> 'INTERNAL';
CREATE TABLE organization.location_capability (location_id → location, capability CHECK same list, PRIMARY KEY (location_id, capability));
-- two plpgsql triggers (location, org_unit): BEFORE INSERT OR UPDATE OF parent_* — walk up with a hop counter,
-- refuse a loop or a chain deeper than 32 (ERRCODE 23514). Indexes: the composite FKs get `(organization_id, parent_*_id)`-shaped indexes; no single-column index that is a prefix of an existing composite unique (DoD §5).
```

Other modules, in place: `V1` drop `audit_log.branch_id` · `V3` seed system location types (`STORE` [HOLD_STOCK, SELL,
RECEIVE], `WAREHOUSE`, `COLD_STORAGE`, `COLLECTION_POINT`, `PRODUCTION` [HOLD_STOCK, RECEIVE], `STOCK_ROOM`,
`QUARANTINE`, `PACKAGING` [HOLD_STOCK], `OFFICE` []) and MAIN's `SYS-TRANSIT` location (usage TRANSIT, HOLD_STOCK) ·
`V4` scope CHECK → `ORGANIZATION | ORG_UNIT | LOCATION` · `V9`/`V11`/`V17` `stock_point_id` → `location_id`, `V9`
`stock_movement.org_unit_id` and `inventory.location_setting` · `V10` `journal_line.cost_center_id` → `org_unit_id`,
add `location_id`, drop `journal_entry.branch_id` · `V13` `goods_receipt`/`direct_purchase` `stock_point_id` →
`location_id` + `org_unit_id` · `V14` sales documents `branch_id` → `location_id` + `org_unit_id`
(`recurring_order_template.location_id`, no stamp) · renamed columns carry their indexes and the `V15` list indexes.

## 6. Aggregates and invariants

- `Location`: not its own parent; a system location (`usage <> INTERNAL`) is immutable and standalone; `code` immutable;
  capabilities are a value set (`@ElementCollection`, **lazy**, loaded by an explicit `LEFT JOIN FETCH`; lists load capabilities for all their ids in one batched query — guide §6.2 forbids an eager collection), defaulted *copied* from its type at creation;
  update refused when archived. The service enforces: parent / org unit / type belong to the same organization (a
  company type is allowed only for its own company), parent active, no active children on archive, policy depth ≤ 12
  (including the moved subtree), archive guards pass.
- `OrgUnit`: same shape; archive refused while it has active sub-units or operates active locations.
- `LocationType`: system types read-only; company types CRUD; default capabilities editable (never rewrites locations).
- Effective org unit of a location = own `operated_by_org_unit_id`, else the nearest ancestor location's, else none.
- Every structure write: per-organization advisory lock → re-read → check authority → write → audit entry.

## 7. Authorization

- `ScopeType` → `ORGANIZATION, ORG_UNIT, LOCATION`; `ScopeRef.orgUnit()` / `.location()`.
- `OrganizationScopeHierarchy`: LOCATION → ancestor locations + the effective org unit chain + organization; ORG_UNIT →
  ancestor org units + organization; one statement, `UNION` + depth cap 32; unknown → no ancestors → deny.
  `identity`'s `AuthorizationServiceImpl` is unchanged.
- `LocationReachQuery.within(orgId, scopes)` → a `Reach` (all, or a set of location ids) — **pure: it takes the scopes, it does not read the caller** (guide §2.1: `api/query` methods do not authorize, and a pure signature is testable with raw SQL). The caller builds the scopes with the new `CurrentUser.scopesHolding(permissions)`; super admin and an organization-scope grant mean "all". Replaces the
  exact-match list filters in `BranchService`, `WarehouseService`, `StockPointAccess`, `PurchasingStockPoints`.
- `RoleAssignmentService`: ORG_UNIT / LOCATION scopes must exist, be active, belong to the role's organization and be `INTERNAL`.

| Action | Manage permission needed at |
|---|---|
| edit name, address, phone, email | the location |
| create a location | the container of the new location (parent location → its org unit → the organization) |
| move, retype, change capabilities, archive / activate | the current container **and** the destination container |
| create / move / archive an org unit | its parent org unit, else the organization (and the destination) |
| `newOrgUnit` on location create | also `ORG_UNIT_MANAGE` at that org unit's parent, else the organization |
| company location types | `ORGANIZATION.LOCATION_TYPE_MANAGE` at the organization; system types read-only |

## 8. API surface and error codes

Published (`organization/api`): `LocationQuery` (`findById`, `findAllById`, `transitOf`), `OrgUnitQuery`,
`LocationReachQuery`; views `LocationView`, `OrgUnitView`, `LocationRef`; types `LocationUsage`, `LocationCapability`. Deleted:
`BranchQuery`, `WarehouseQuery`, `StockPointQuery`, their views and types, inventory's `StockPointRef`.
New contract `platform/api/guard/LocationArchiveGuard`, implemented in `inventory/internal/guard` and
`sales/internal/guard`.

Endpoints (`/api/v1`): `GET /organizations/{orgId}/locations`, `POST /locations` (optional `Idempotency-Key`, optional
`newOrgUnit`), `GET|PUT /locations/{id}` (`If-Match`), `POST /locations/{id}/archive|activate`; the same for `/org-units`;
`/organizations/{orgId}/location-types` + `/location-types/{id}` (+ archive / activate); `GET /inventory/locations` (picker, requester rule); `GET /inventory/availability`;
`GET|PUT /inventory/locations/{locationId}/settings`. Removed: `/branches`, `/warehouses`, `/stock-points`.

Permissions: `ORGANIZATION.LOCATION_READ`, `LOCATION_MANAGE`, `ORG_UNIT_READ`, `ORG_UNIT_MANAGE`, `LOCATION_TYPE_MANAGE`
(replace `BRANCH_*`, `WAREHOUSE_*`); `INVENTORY.SETTINGS_MANAGE`.

Error codes (each description names the fix; catalog regenerated): `LOCATION.NOT_FOUND`, `CODE_TAKEN`, `IS_SYSTEM`,
`PARENT_LOOP`, `PARENT_INACTIVE`, `TOO_DEEP`, `HAS_ACTIVE_CHILDREN`, `IN_USE` (25c), `ONE_ORG_UNIT_CHOICE`, `ORGANIZATION_INACTIVE` · `ORG_UNIT.NOT_FOUND`, `CODE_TAKEN`, `PARENT_LOOP`, `PARENT_INACTIVE`, `TOO_DEEP`,
`HAS_ACTIVE_CHILDREN`, `OPERATES_ACTIVE_LOCATIONS` · `LOCATION_TYPE.NOT_FOUND`, `CODE_TAKEN`, `IS_SYSTEM` ·
`ORGANIZATION.HAS_ACTIVE_LOCATIONS`, `HAS_ACTIVE_ORG_UNITS` · `INVENTORY.LOCATION_NOT_FOUND`, `LOCATION_INACTIVE`,
`SAME_LOCATION_TRANSFER`, `LOCATION_CANNOT_HOLD_STOCK` · `SALES.LOCATION_INACTIVE`, `LOCATION_CANNOT_SELL` ·
`PURCHASING.LOCATION_*`, `LOCATION_CANNOT_RECEIVE` · `ACCOUNTING.LOCATION_NOT_FOUND`, `ORG_UNIT_NOT_FOUND`.
`ErrorCatalogTest.VALID_PREFIXES`: `BRANCH`, `WAREHOUSE` → `LOCATION`, `ORG_UNIT`, `LOCATION_TYPE`.

## 9. Slices, files, tests, and how the owner verifies each

| # | Slice | Size |
|---|---|---|
| 0 | Prep: board pause (B-003) · this plan doc · rules · memory · PROGRESS entry | S, docs — **done** |
| a | Organization model alongside the old tables: triggers, audit, container authority | L — **done 2026-10-15** |
| b | The switch: every consumer, every rename, old code deleted — atomic, scripted | XL — **done** |
| c | Inventory behavior | M — **done** |
| d | Accounting tags | S–M — **done** |
| e | Sales and purchasing behavior | M — **done** |
| f | Demo, docs sweep, final contract, audits | M — **done** |

**25a** — `organization/internal/domain/{Location,OrgUnit,LocationType}.java`, `internal/persistence/*Repository`,
`internal/domain/ContainerPolicy.java` (stateless: which scopes an action needs — the guide keeps policy classes out of `internal/service`), `internal/service/{LocationService,OrgUnitService,LocationTypeService}.java` (each calls `authorization.require` on what the policy returns),
`internal/web/{Location,OrgUnit,LocationType}Controller.java` + requests, `internal/security/OrganizationScopeHierarchy.java`,
`internal/permission/*`, `internal/error/OrganizationError.java`, `V2`/`V3`/`V4`, `identity/.../RoleAssignmentService.java`,
`platform/api/security/{ScopeType,ScopeRef}.java`. Tests: `LocationRulesTest`, `LocationApiIT`, `OrgUnitApiIT`,
`LocationTypeApiIT`, `LocationTreeDatabaseIT` (7), `LocationTreeConcurrencyIT` (4), `ContainerAuthorityIT` (6),
`ReachEqualsHasIT` (6), `OrganizationPublishedApiIT`, `ScopeHierarchyIT`, audit assertions; `TestIdentities`
gains `location`, `orgUnit`, `transitLocation`. Idempotent create with `newOrgUnit` (5).
*Owner checks:* curl a Region → Area → store (with `newOrgUnit`) → back room, plus a DC; `GET /locations` as an
Area-scoped user shows store and back room, not the DC; a store manager's `PUT` with a new parent is 403;
`UPDATE organization.location SET parent_location_id = id` is refused; `SELECT action, payload FROM platform.audit_log
WHERE action LIKE 'LOCATION.%'`.

**25b** — delete `Branch*`, `Warehouse*`, `StockPoint*` (organization), `/stock-points`, `StockPointRef`, BRANCH /
WAREHOUSE scopes and permissions, both tables, the SYS-TRANSIT warehouse seed; move every consumer to
`LocationQuery` / `LocationReachQuery` / `ScopeRef.location` **with the final names** (`locationId`, `fromLocationId`,
`toLocationId`, `location_id`, error renames); `InventoryLocations` replaces `StockPointAccess`; fixtures onto
`TestIdentities` (scripted, then read by hand); access matrices renamed and kept; catalogs regenerated; guide
§2.1/§2.3/§2.4 and spec §12 examples updated.
*Owner checks:* `grep -rE "BranchQuery|WarehouseQuery|StockPointQuery|stock_point|stockPoint|ScopeRef\.(branch|warehouse)" core/src`
returns nothing; a quick sale and a transfer over curl with location ids; `\dt organization.*` shows no branch / warehouse.

**25c** — `HOLD_STOCK` on arrival; `inventory.location_setting` + settings endpoint; `stock_movement.org_unit_id`
stamped by the ledger; `InventoryLocationArchiveGuard`; picker. Tests: transfer to an OFFICE refused; draining after
`HOLD_STOCK` off works; stamp IT on a raw-SQL tree; archive refused with stock / reservation / open transfer;
picker shows a location the requester holds no grant at; reconciliation (2) and last-unit race (4) stay green.
*Owner checks:* switch `HOLD_STOCK` off at the DC → receipt refused, transfer out works; archive a location with
stock → `LOCATION.IN_USE` naming the blocker.

**25d** — `JournalCommand(organizationId, locationId, orgUnitId, …)`; `PostingServiceImpl` validates both and stamps
every line; reversal copies tags; manual journal optional tags; filters `?locationId` / `?orgUnitId` (sub-units
included); callers pass `locationId`. Tests: raw-SQL `AccountingPublishedApiIT`; foreign and system location refused;
trial balance (3) and closed period (8) stay green.
*Owner check:* `SELECT org_unit_id, location_id, SUM(credit - debit) FROM accounting.journal_line GROUP BY 1, 2`.

**25e** — `SELL` / `RECEIVE` checks; `org_unit_id` stamps; list filters through `LocationReachQuery`; `LocationRef`
labels; `SalesLocationArchiveGuard`. Tests: `SalesLocationAccessIT`, `PurchasingLocationAccessIT` with org-unit-grant cascade;
capability refusals; **stamp test** (move a store to another org unit → old documents still say the old one);
end-to-end (9) asserts tags on documents, journal lines and stock movements; test 6 on direct id.
*Owner checks:* switch `SELL` on at Central DC → a B2B quick sale works; off → 409 with the fix in the message.

**25f** — `scripts/demo/load_demo.py` (chain with region and area org units, stores with back rooms, DC selling B2B,
head office with no stock, grants at ORG_UNIT and LOCATION; run on a throwaway database, then dropped); B-003 final
contract; docs sweep and grep gate; `OpenApiTruthIT` coverage; query-count budget IT; the four audits.

The nine tests: **4** tree concurrency and last-unit race · **5** `newOrgUnit` idempotency · **6** structure
authority, reach, direct-id 404 · **7** raw-SQL cycle / depth refused · **9** end-to-end with tags. 1, 2, 3, 8 stay green.

## 10. Known limits and extension paths

| Future need | Today | Added later by |
|---|---|---|
| Sell at one location, ship from another | the selling location is the stock location | nullable `sales_order.fulfil_from_location_id` (`delivery.location_id` already records where stock left) |
| Sale attributed to a channel, not the location's org unit | stamp = location's effective org unit | accept an optional explicit `org_unit_id` |
| Reorganization effective from a date; backdated documents | stamped at record time | `location_org_unit_assignment(valid_from)`; until then, rebuild from the audit trail |
| Consignment / 3PL-owned stock | ledger grain (location, product, batch) | an owner dimension — its own plan |
| Bins / WMS | none | warehouse-operations table under a location |
| Price lists, assortment, POS by store group | not built | profile tables keyed by `location_id`, resolved via the org-unit chain |
| Customers owned by a region | org-wide | `customer.org_unit_id` + the ORG_UNIT scope |
| GL inventory by org unit after transfers | not postable | stock ledger for inventory, GL for P&L; inter-unit postings with the stock-adjustment GL plan |
| Services-only company | every sale names a location | one "Head office" location with `SELL`, no stock |
| Faster authorization at scale | ≤ 2 statements per check | request-scoped memo, then materialized path (measure first) |

## 11. How this fits every business the owner named

| Business | Org units | Locations | Capabilities that matter | Other modules it will need |
|---|---|---|---|---|
| Distributor / supply chain (today) | branches, sales dept | DCs, stores, In transit, vans, 3PL warehouse | HOLD_STOCK, SELL, RECEIVE | transfers ✓, routes later |
| Manufacturer (dairy: milk → ghee) | plant, production dept | factory → raw store, line 1, QC room, FG store | PRODUCE, QUARANTINE | BOM, production orders, batch tree |
| Retail chain (Shwapno) | country → region → area → store | each store → shop floor, back room; regional DCs | SELL, POS | POS, price lists by store group, replenishment |
| Furniture shop | showroom, workshop | showroom, workshop, warehouse | SELL, PRODUCE, SERVICE | made-to-order, installation jobs |
| Software company | departments, teams, projects | one head office (no stock) | SELL | services, subscriptions, timesheets |
| Real estate | projects, sales office | project site → building → floor → space | RENT_OUT, SELL | leases, installments, maintenance |

Compared with the big ERPs: SAP separates company code / org units and profit centers / plants and storage
locations; Odoo moves stock location → location; Business Central has per-location switches; none gives a small business
open location types and capabilities without consultants. This design takes the separation, the movement model and the
switches, and keeps cost at the stock-holding location so bins can arrive later without touching the ledger.

## 12. Open questions

None.

Recorded choices the owner may reverse: the archive guard as a sixth connection kind (flagged in
the guide and the decision log); `org_unit.kind` as a free label rather than a table; every sale naming a location
even for a services-only company.

## 13. Conformance with `docs/core` (checked 2026-10-15 against guide §1–§7 and the definition of done)

Implementation follows the guide's order inside every slice: **schema first → aggregate with its rules as methods →
aggregate unit tests → repository → service → controller → integration test against real Postgres asserting what
the database refuses → then the auditor** (§5). Each slice ends with PROGRESS updated and its manual steps run.
Where reading the docs changed this plan:

| Clause | What it required | Change |
|---|---|---|
| Guide §6.2 | an eager `@ElementCollection` is an N+1 | capabilities are lazy + `JOIN FETCH`, batched for lists, with a query-count test (≤ constant statements for 1 or 50 locations) |
| Guide §1 table | `internal/service` holds no policy classes or utilities | the authority rules are a pure `internal/domain/ContainerPolicy`; services do the `require` calls (replaces the `StructureAuthority` helper) |
| Guide §1 table | `internal/guard` is not a listed package | allowed as the home for implementations of `platform/api/guard` contracts, by analogy with `internal/security`; done in 25c (guide §1 and DoD §1 rows), and `ModuleBoundaryTest` gets no exception |
| Guide §2 | exactly five ways modules connect; a sixth is written in a plan | `LocationArchiveGuard` is written here and in the PROGRESS decision log; done in 25c (guide §2.6) |
| Guide §2.1 | `api/query` methods do not authorize | `LocationReachQuery.within` is pure; `CurrentUser.scopesHolding` builds its input |
| Guide §6.1 / `AuditLog` | audit entries commit in their own transaction | the structure audit is the last step, after `saveAndFlush`, so a trigger or constraint refusal cannot leave a false "moved" entry (the `RoleService` pattern) |
| DoD §7 | creates authorize **before** any existence check | create/move authorize the container scope first; an unknown parent and a forbidden parent give the same response, proven by a body-comparing test |
| DoD §10 | uniqueness tested in both directions | same `code` in two organizations is allowed, twice in one is refused — for locations, org units and company location types |
| DoD §5 | no strict-prefix index; every list measured and paginated | see §5; the lists (locations, org units, types) are plain lists **bounded by the domain** - hundreds of rows, like branches and warehouses before them, which DoD §5 allows - because their filters (type, capability, parent, text) do not fit a keyset page; `LocationQueryCountIT` proves the cost is flat in the number of rows |
| DoD §0 | plan has no open questions | §12 above |
| DoD §11 | no TODO left | the `WarehouseService` archive TODO is paid by the guard, not carried |
