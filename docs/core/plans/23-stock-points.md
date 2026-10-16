# Plan 23 — branch sells, warehouse stores, both hold stock; stock moves between any two

Status: **approved by the owner 2026-10-12 and built 2026-10-12 → 2026-10-14 (slices 23a–23f; see "Build notes" at the end).**
**Partly superseded by plan 25 (2026-10-15):** `branch`, `warehouse` and the "stock point" glue become `location` and `org_unit` (`25-location-and-org-unit-model.md`). The transfer documents, the in-transit idea (now a system location), the sales/purchasing document rules and the ledger behaviour carry over; the table, scope and endpoint names do not.
Originally proposed after the owner rejected the merged-table design. Source: owner requirements in
`docs/shared/threads/O-001-branch-and-warehouse-on-documents.md`, a code audit, and the owner's story
(branch in place A, warehouse in place B).

> **As built differs from §§4–17 in five places — read §18, it wins.** (1) No forward-only migrations `V19`–`V23`
> exist: the project is pre-production, so every change went into its module's own migration file
> (`V1`, `V2`, `V3`, `V9`, `V11`, `V13`, `V14`) and only the genuinely new transfer tables got a file of their own
> (`V17`). (2) The `RETAIL` warehouse type is gone, not "retired". (3) A sale names a branch and nothing else: the
> sales tables carry no stock-point/warehouse column at all. (4) No purchasing document names a branch (not even an
> optional one); only goods receipts and direct purchases name a stock point. (5) "Old documents keep working"
> (R7) no longer applies — there are no old documents.

**Rejected, and why it is not in this plan:** merging `branch` and `warehouse` into one `location` table
(first draft of this plan). The owner wants them to stay two separate things — a branch is the front store
and the selling point, a warehouse is a storing point, they are not connected to each other. Nothing below
merges, copies or moves master data.

## 1. What the owner asked for

1. A **branch** is the front store: it has **its own stock** and it is the **only selling point**. A
   customer buys from a branch (paikari, khushra — retail or wholesale, no difference to the system).
2. A **warehouse** is a storing/inventory point. It has **types** (main, cold storage, production/
   manufacturing wing, …) — already built. A warehouse **never sells to a customer**.
3. Branch and warehouse are **not connected**: neither belongs to the other; both sit directly under the
   organization.
4. When a branch runs out it **requests stock from a warehouse** (the nearest or the farthest — the human
   chooses); the stock is **transferred from the warehouse**.
5. Stock transfers happen **warehouse → warehouse** (e.g. manufacturing wing → storage), **warehouse →
   branch**, and also **branch → branch** and **branch → warehouse**.
6. **When selling, the user selects only a branch** — never a warehouse.
7. Audit question: does a branch need a warehouse to hold stock? (answer in 2.1: today yes; after this plan no).

## 2. Audit — what the system does today

Method: schema V1–V16, the `organization`, `inventory`, `sales`, `purchasing`, `accounting`, `identity`,
`platform` code, the architecture spec, tests, the demo loader, the web app's file count. Checked, not
recalled.

### 2.1 Does a branch need a warehouse to hold stock? Today: **yes** — that is the root cause

- The stock ledger (`inventory.stock_movement`, `stock_balance`, `stock_reservation`) is keyed by
  `warehouse_id` only. `organization.branch` holds nothing; a branch cannot receive, hold, reserve or sell a
  unit. `InventoryService` resolves every place through `WarehouseQuery`; a branch id is refused as "no such
  warehouse".
- So a shop has to be faked as a "RETAIL" warehouse plus a branch, and every stock document carries **both**
  (`branch_id NOT NULL` and `warehouse_id NOT NULL` on sales order, delivery, standing order, goods receipt,
  direct purchase). That is what the owner calls "I have to select both".
- The spec states it as design: *"a branch may keep a small store"* — a branch was never meant to hold stock.

### 2.2 A branch authorises nothing today

- `ScopeRef.branch(...)` is used **only** in `BranchService` (editing the branch record). Every business
  check is `ScopeRef.warehouse(...)` (34 uses) or `ScopeRef.organization(...)`. Branch and warehouse are
  siblings in `OrganizationScopeHierarchy`, so a branch grant reaches no warehouse.
- Result: a **branch manager cannot sell, receive or move stock** with a branch role. A shop cashier cannot
  collect cash at their own shop (`SALES.RECEIVE` is organization-scoped).

### 2.3 Transfers exist but are instant, warehouse-only, and have no document

- `POST /inventory/transfers` posts `TRANSFER_OUT` + `TRANSFER_IN` in one transaction (locks the two balance
  rows in id order, moves at the source's moving-average cost, needs `INVENTORY.TRANSFER` at both ends).
- No request, no dispatch, no receiving, no "in transit", no number, no document, no shortage handling. The
  spec (§8.6) says so on purpose and names the remedy: *"a transit pseudo-warehouse … without schema
  change"*; the `TRANSIT` warehouse type already exists, unused.

### 2.4 Selling is not restricted by place today

`V2__organization.sql` says the opposite of the owner's rule (*"a bulk MAIN warehouse selling directly to a
walk-in customer is ordinary"*); sales accepts any active warehouse; the demo sells a hotel's order straight
from the main warehouse.

### 2.5 The seam is small — this is why "keep both tables" is cheap

- **The whole system reaches a warehouse through five methods of `WarehouseQuery`** — `existsAndActive`,
  `organizationOf`, `allowsNegativeStock`, `summariesOf`, `findByOrganization` — in 11 files (inventory 2,
  sales/purchasing the rest). Branches are reached through three (`findById`, `existsAndActive`,
  `summariesOf`). One new published read that answers for **either** table replaces that seam.
- **No foreign key points at `branch` or `warehouse` from outside the organization schema** (rule: no
  cross-module FK). The ledger and documents hold plain `uuid`s. UUIDv7 ids are globally unique, so a stock
  row can hold a branch id *or* a warehouse id without ambiguity, and nothing is copied or renumbered.
- `journal_entry.branch_id` and `audit_log.branch_id` are already optional reporting tags; with sales only at
  branches, the tag becomes **more** accurate (revenue and cost of goods land on the branch that sold).
- Document numbers are sequenced per organization already; numbering is untouched.

### 2.6 Wide parts (measured)

`core` main: warehouse-named code in inventory 30 files, sales 29, organization 19, purchasing 17, identity 9;
branch-named code in sales 33, purchasing 31, organization 20, platform 20, accounting 12, identity 11. Tests:
53 of 127 files mention branch, 52 warehouse (35 / 40 insert rows with raw SQL). `web/src`: 131 / 176 files.
Demo loader: 28 lines. Most of this is **renaming one field** (`warehouseId` → `stockPointId` on stock
data) and **deleting the second picker** on sales documents.

### 2.7 Findings the plan must handle

1. **Historic documents** already hold a branch *and* a warehouse (sales orders, deliveries, GRNs). Their
   warehouse stays valid because the warehouse table stays. Reversals of old warehouse-made deliveries must
   keep working (§5, R7).
2. **Roles granted at a warehouse that carry `SALES.SELL`** (the demo storekeeper) stop being able to sell —
   intended. Pre-check query in §10 lists them so the owner re-grants at the branch.
3. **Valuation in transit:** moving weighted average is the one valuation decision. A shared in-transit place
   blends the cost of concurrent transfers of one product (total value is conserved). Accepted, written down
   (§6.4).
4. **Adjustments are not posted to the general ledger** (inventory has no accounting dependency); transit
   shortages follow the same rule. Not new; flagged in `BACKLOG.md`.
5. **A warehouse has no address or phone** (a branch does). "Nearest or farthest warehouse" needs the human to
   know where each is, so the warehouse gains the same optional address/phone/email columns (§4.1).
6. **Third-party-owned franchises** are customers (they *buy*), not branches. This plan models company-owned
   outlets (§12).
7. **`RETAIL` warehouse type** (a shop floor) is redundant once a branch holds stock; existing rows stay valid,
   new ones are refused (§4.1).

## 3. The model — two kinds of place, one stock ledger

```
organization
  ├── branch      (front store)  sells · holds stock · takes money · requests/sends/receives stock
  └── warehouse   (store)        holds stock · receives from suppliers · requests/sends/receives stock
                                 never sells · has a type (MAIN, COLD_STORAGE, PRODUCTION, …)
```
**Stock point** is not a table. It is the word for "a place where stock lives": a branch or a warehouse. The
stock ledger, balances, reservations, transfers, availability and adjustments are keyed by a stock-point id
and work identically for both. `organization` publishes one read, `StockPointQuery`, that finds an id in
either table (one SQL round trip) and answers: kind, organization, active, allow-negative, code, name, and the
**authorisation scope** to check (`BRANCH` scope for a branch, `WAREHOUSE` scope for a warehouse).

| | Branch | Warehouse |
|---|---|---|
| Table | `organization.branch` (unchanged identity) | `organization.warehouse` (unchanged identity) |
| Holds stock (ledger rows) | **yes** (new) | yes |
| Sells to customers | **yes — only place that can** | **no** |
| Sales order / delivery / invoice / receipt name it | **yes** (`branchId`, and nothing else) | never |
| Receives goods from a supplier | yes (a shop buying local milk) | yes |
| Transfers out / in | yes | yes |
| Scope for roles | `BRANCH` | `WAREHOUSE` |
| Allow-negative-stock | new column on branch (default false) | existing |
| Address, phone, email | existing | **new, optional** |
| Types | — | MAIN, COLD_STORAGE, PRODUCTION, PACKAGING, COLLECTION_POINT, QUARANTINE, TRANSIT (system) |

## 4. Schema (forward-only Flyway; numbers follow plan 22's `V17`/`V18`)

### 4.1 `V19__stock_points.sql` — additive only, no data moved
```sql
ALTER TABLE organization.branch    ADD COLUMN allow_negative_stock boolean NOT NULL DEFAULT false;
ALTER TABLE organization.warehouse ADD COLUMN address_line1 varchar(200), … address_country varchar(2),
                                   ADD COLUMN phone varchar(50), ADD COLUMN email varchar(200),
                                   ADD COLUMN is_system boolean NOT NULL DEFAULT false;
ALTER TABLE organization.warehouse ADD CONSTRAINT warehouse_system_is_transit
    CHECK (NOT is_system OR type = 'TRANSIT');
CREATE UNIQUE INDEX warehouse_one_transit_per_org ON organization.warehouse (organization_id) WHERE is_system;
```
`RETAIL` stays in the CHECK list so existing rows remain valid; the API refuses to create or change to it.

### 4.2 `V20__stock_point_columns.sql` — one rename per ledger table (DDL only; ledger rows untouched)
`inventory.stock_movement`, `stock_balance`, `stock_reservation`: `warehouse_id` → `stock_point_id`
(PK `(stock_point_id, product_id, batch_id)`; indexes follow the column; index names get renamed in the same
file). Renaming a column is DDL and is allowed on append-only tables — **no row is updated**.

### 4.3 `V21__stock_transfer.sql` — the transfer document
```sql
CREATE TABLE inventory.stock_transfer (
    id uuid PRIMARY KEY DEFAULT uuidv7(),
    organization_id uuid NOT NULL,
    transfer_no varchar(30) NOT NULL,
    from_stock_point_id uuid NOT NULL,              -- ships
    to_stock_point_id   uuid NOT NULL,              -- receives
    status varchar(12) NOT NULL DEFAULT 'REQUESTED',
    initiated_by varchar(4) NOT NULL,               -- 'TO' (receiver asked) | 'FROM' (sender pushed)
    occurred_at timestamptz NOT NULL,
    dispatched_at timestamptz, received_at timestamptz,
    memo varchar(500),
    created_at, created_by, updated_at, updated_by, version bigint NOT NULL DEFAULT 0,
    CONSTRAINT stock_transfer_no_unique UNIQUE (organization_id, transfer_no),
    CONSTRAINT stock_transfer_places_differ CHECK (from_stock_point_id <> to_stock_point_id),
    CONSTRAINT stock_transfer_status_valid CHECK (status IN
        ('REQUESTED','DISPATCHED','RECEIVED','REJECTED','CANCELLED'))
);
CREATE TABLE inventory.stock_transfer_line (
    id uuid PRIMARY KEY DEFAULT uuidv7(),
    stock_transfer_id uuid NOT NULL REFERENCES inventory.stock_transfer (id),
    line_no smallint NOT NULL,
    product_id uuid NOT NULL,
    batch_id uuid NOT NULL DEFAULT '00000000-0000-0000-0000-000000000000',
    requested_quantity numeric(19,6) NOT NULL,
    dispatched_quantity numeric(19,6),
    received_quantity   numeric(19,6),
    unit_cost numeric(19,4),                        -- frozen at dispatch: the sender's moving average
    CONSTRAINT stock_transfer_line_unique UNIQUE (stock_transfer_id, line_no),
    CONSTRAINT stock_transfer_line_quantities CHECK (requested_quantity > 0
        AND (dispatched_quantity IS NULL OR dispatched_quantity >= 0)
        AND (received_quantity IS NULL OR (dispatched_quantity IS NOT NULL
             AND received_quantity >= 0 AND received_quantity <= dispatched_quantity)))
);
```
`stock_movement_reason_code_valid` also gains `TRANSIT_LOSS` (an `ADJUSTMENT_OUT` reason). Transfer movements
use `source_doc_type = 'TRANSFER'`, `source_doc_id` = the transfer id (today a random UUID with no document).

### 4.4 `V22__sales_stock_point.sql`
`sales.sales_order`, `delivery`, `recurring_order_template`: `warehouse_id` → `stock_point_id` (history keeps
the warehouse it used; **new rows store the branch id here**, because the branch is where stock now lives).
`branch_id` stays `NOT NULL` — it is the one place the user chose.

### 4.5 `V23__purchasing_stock_point.sql`
`purchasing.goods_receipt`, `direct_purchase`: `warehouse_id` → `stock_point_id` (a warehouse **or** a branch).
`branch_id` becomes **nullable** on `purchase_order`, `goods_receipt`, `direct_purchase`, `supplier_invoice`,
`supplier_payment`: a central warehouse buying raw milk is not "a branch's" purchase. Existing rows keep
their branch; new documents set it only when the user (or the receiving point being a branch) gives one.

## 5. Rules (the owner's rules as invariants)

| # | Rule | Enforced |
|---|---|---|
| R1 | Branch and warehouse are siblings under the organization; neither has a parent | schema (no such column) |
| R2 | **Sales documents name a branch only.** The API has no warehouse field; the order's stock point *is* the branch | request records, `SalesOrder.create` |
| R3 | A warehouse id given where a branch is required is refused as "no such branch" | `SalesValidation` (lookup in `branch`) |
| R4 | A warehouse never appears as seller on an invoice or receipt | R2 by construction |
| R5 | Stock can be received, adjusted, counted and transferred at any **active, non-system** stock point | `StockPointQuery` in `inventory`/`purchasing` |
| R6 | A transfer's ends differ and belong to the same organization | `StockTransfer`; foreign id → the missing-id 404 |
| R7 | History is never rewritten; old documents stay readable and **reversible** (a delivery made from a warehouse in the past can still be reversed at that warehouse) | creation checks only; reversal path reads the stored `stock_point_id` |
| R8 | In-transit stock is stock: every unit is at exactly one place at all times | paired movements; test 2 |
| R9 | Stock never goes negative at a place unless it allows it | unchanged (`StockBalance.issue`) |

Consequence (not a bug): **wholesale/B2B customers buy from a branch** — you create e.g. a "Dhaka Wholesale"
branch that holds stock for hotels and bulk dealers. The demo is rebuilt that way.

## 6. The transfer — one system, three ways to move through it

One `StockTransfer` aggregate (same philosophy as plan 14: staged / instant over the same documents).

### 6.1 States
`REQUESTED → DISPATCHED → RECEIVED`, plus `REJECTED` (sender refuses) and `CANCELLED` (requester withdraws,
only before dispatch). No `APPROVED`, no reservation at request time: a request is a non-binding ask; the
sender decides at dispatch what it can really send. (No workflow engine.)

### 6.2 The flows
1. **Staged — the owner's story:** the branch `request`s from a warehouse (product, quantity) → the warehouse
   `dispatch`es what it has (may send less; may pick batches) → the branch `receive`s what arrived.
2. **Send:** a warehouse (or branch) creates and dispatches in one call; the other end still `receive`s.
3. **Instant:** today's `POST /inventory/transfers` stays, implemented as send + receive in one transaction
   through the **same aggregate** — it creates a numbered, RECEIVED transfer. No parallel mechanism.
Works for every pair: warehouse→warehouse (manufacturing wing → store), warehouse→branch, branch→branch,
branch→warehouse.

### 6.3 Postings (stock ledger only, append-only)
- **Dispatch:** per line, `TRANSFER_OUT` at the sender and `TRANSFER_IN` at the organization's in-transit
  warehouse, at the sender's moving-average cost (frozen into `unit_cost`).
- **Receive:** `TRANSFER_OUT` from in-transit and `TRANSFER_IN` at the receiver for `received_quantity`; a
  shortfall (`dispatched − received`) is an `ADJUSTMENT_OUT` at in-transit with reason `TRANSIT_LOSS` — nothing
  silently stays in transit.
- **Concurrency:** the transfer row is locked for dispatch/receive/cancel/reject (a double click or two
  actors cannot apply a transition twice); balance rows are locked in id order (as today).
- **No journal entry:** inventory is one general-ledger account for the whole organization, so moving stock
  between its places changes no GL balance. Value per place comes from the stock ledger.

### 6.4 The in-transit place
One system **warehouse** per organization (`is_system`, type `TRANSIT`, code `TRANSIT`, name "In transit"),
created with the organization (listener, as plan 18b did for the chart) and backfilled at start-up; hidden
from pickers; refused on every ordinary document. Pooled-cost blending is the accepted limitation (2.7.3).

### 6.5 Authorisation (rule 12; 404 not 403 out of scope)
`INVENTORY.TRANSFER` is replaced by three permissions (a migration grants them to every role that held it):
- `INVENTORY.TRANSFER_REQUEST` — at the **receiving** stock point (a branch manager at their branch).
- `INVENTORY.TRANSFER_DISPATCH` — at the **sending** stock point (the warehouse user); also reject.
- `INVENTORY.TRANSFER_RECEIVE` — at the **receiving** stock point.
A transfer is readable with `INVENTORY.READ` at **either** end; anyone else gets the missing-id 404.

### 6.6 Seeing where stock is
`GET /inventory/availability?productId=` — which of the organization's stock points hold the product and how
much (on hand − reserved), limited to places the caller may read, with the warehouse's address/phone (2.7.5),
so a branch can choose the nearest or the farthest warehouse itself. (No automatic distance ranking: that
needs coordinates the data does not have — backlog.)

## 7. Permissions and scope — the branch finally authorises something

Scope types and the hierarchy are **unchanged** (`ORGANIZATION`, `BRANCH`, `WAREHOUSE`; siblings). What
changes is *which scope each check uses*. A stock-point check asks `StockPointView.scope()`: `BRANCH` scope for
a branch, `WAREHOUSE` scope for a warehouse. An organization grant still covers everything.

| Check | Before | After |
|---|---|---|
| `SALES.SELL` | warehouse | **the order's branch** (so a branch role can sell) |
| `SALES.READ` on orders, deliveries, invoices, receipts | warehouse / organization | **the document's branch** |
| `SALES.RECEIVE` (collect money) | organization | **the receipt's branch** — a shop cashier collects at their own shop |
| `INVENTORY.READ/ADJUST` | warehouse | the stock point's own scope (branch or warehouse) |
| `PURCHASING.RECEIVE/DIRECT_PURCHASE/READ` on GRN, direct purchase | warehouse | the receiving stock point's scope |
| `PURCHASING.READ` on purchase orders | organization or any warehouse of it | organization, the PO's branch if it has one, or any stock point of the organization (the storekeeper must open a PO to receive against it) |
| `PURCHASING.INVOICE/PAY`, statements, customer prices, templates, user/role admin | organization | **unchanged** |
| lists | organization scope or `?branchId=` / `?stockPointId=` | same; out of scope → empty page (rule 16) |

This supersedes the table of plan 19f.3, which fixed the old model.

## 8. API surface and error codes (breaking by design; a `CONTRACT` thread per slice)

- `GET /api/v1/stock-points?organizationId=&kind=&q=` — read-only picker: branches and warehouses together
  (`id, kind, code, name, warehouseType, address…`), system places excluded. Master-data endpoints
  `/branches` and `/warehouses` are **unchanged** (separate, as requested), plus the new fields (branch
  `allowNegativeStock`; warehouse address/phone/email).
- **Sales:** `warehouseId` removed from sales-order, quick-sale, delivery and standing-order requests and
  filters; `branchId` is the one place. Responses show the branch and, for old documents, `stockPointId/Code`.
- **Inventory:** `warehouseId` → `stockPointId` on balances, movements, reservations, adjustments, transfers;
  `GET /inventory/availability`.
- **Purchasing:** goods receipt and direct purchase take `stockPointId` (warehouse **or** branch) instead of
  `warehouseId`; `branchId` becomes optional on purchase order, GRN, direct purchase, supplier invoice, supplier
  payment.
- **`/api/v1/stock-transfers`**: `POST` (`mode`: `REQUEST` | `SEND`), `POST /{id}/dispatch|receive|reject|cancel`,
  `GET /{id}`, `GET` (cursor; filters `fromStockPointId`, `toStockPointId`, `status`, `q` on the number).
  `POST /inventory/transfers` stays (instant). All state changes require `Idempotency-Key` (rule 13).
- **New error codes** (each with `description()`, catalog regenerated): `ORGANIZATION.STOCK_POINT_NOT_FOUND`,
  `INVENTORY.STOCK_POINT_CANNOT_HOLD_STOCK` (the system in-transit place), `INVENTORY.TRANSFER_NOT_FOUND`,
  `INVENTORY.TRANSFER_SAME_STOCK_POINT`, `INVENTORY.TRANSFER_NOT_REQUESTED`, `INVENTORY.TRANSFER_NOT_DISPATCHED`,
  `INVENTORY.TRANSFER_ALREADY_FINAL`, `INVENTORY.TRANSFER_OVER_DISPATCH`, `INVENTORY.TRANSFER_OVER_RECEIPT`,
  `ORGANIZATION.WAREHOUSE_TYPE_RETIRED` (creating a `RETAIL` warehouse). `*.WAREHOUSE_INACTIVE` /
  `*.WAREHOUSE_NOT_FOUND` on sales/purchasing become the stock-point or branch equivalents (the exact diff is
  generated by each slice).

## 9. What changes, by module

- **organization:** `StockPointQuery` + `StockPointView` (published; `scope()`), `GET /stock-points`; branch
  `allow_negative_stock`; warehouse address/phone/email/`is_system`; the in-transit warehouse (listener +
  backfill); retire `RETAIL` for new rows. `BranchQuery`/`WarehouseQuery` stay for master-data reads and
  labels.
- **inventory:** keyed by stock point throughout (30 files, mostly the rename); validations through
  `StockPointQuery`; `StockTransfer` aggregate/service/controller; `TRANSIT_LOSS`; availability read.
- **sales:** drop the warehouse field and picker; branch-only; scopes per §7; templates, quick sale, due
  deliveries; invoices/receipts keep `branch_id`.
- **purchasing:** GRN/direct purchase take a stock point; branch optional; scopes per §7.
- **accounting / audit:** nothing structural — the branch tag already exists and becomes the selling branch.
  Receipts at a warehouse post with no branch tag.
- **identity:** new transfer permissions in the catalog; role grants unchanged in shape (a `BRANCH` grant now
  works for sales/inventory/purchasing receive).
- **web (not this plan):** one place on every sales form; transfer screens; stock pages by stock point.

## 10. Migration safety

No master data is copied, merged or renumbered, no ledger row is updated, no id changes. The migrations are
column additions and renames. Before `V22`/`V23` a human can run:
```sql
-- 1. roles that let someone SELL (or collect money) at a warehouse: they lose that power by design
SELECT ra.account_id, ra.scope_id, r.code FROM identity.role_assignment ra
JOIN identity.role r ON r.id = ra.role_id
JOIN identity.role_permission rp ON rp.role_id = r.id
WHERE ra.scope_type = 'WAREHOUSE' AND rp.permission_code IN ('SALES.SELL','SALES.RECEIVE');
-- 2. warehouses typed RETAIL (still valid, cannot be created again)
SELECT id, code, name FROM organization.warehouse WHERE type = 'RETAIL';
-- 3. sales documents that came from a warehouse (history, stay readable and reversible)
SELECT count(*) FROM sales.delivery d WHERE NOT EXISTS (SELECT 1 FROM organization.branch b WHERE b.id = d.warehouse_id);
```
A Flyway test seeds a branch, a warehouse, balances, movements, a delivery from a warehouse and a reservation,
migrates, and asserts every row is intact under the new column name and a historic delivery can still be
reversed (R7). Test 2 (reconciliation) and test 3 (trial balance) run before and after.

## 11. Slices (each: migration + code + tests + hand-check; the full suite is green after each)

| Slice | Content | Size | Contract |
|---|---|---|---|
| **23a** | `V19`; `StockPointQuery`/`StockPointView`/`GET /stock-points`; branch negative-stock flag; warehouse address fields; in-transit warehouse (+backfill); `RETAIL` retired for new rows | M | new read endpoint; two new optional fields |
| **23b** | `V20` rename; inventory keyed by stock point via `StockPointQuery`; scopes by kind; `stockPointId` on inventory endpoints; availability read; a branch can now hold stock (receive/adjust) | M | `warehouseId` → `stockPointId` on inventory |
| **23c** | `V21`; `StockTransfer`: request/send/dispatch/receive/reject/cancel, transit postings, shortage, instant endpoint re-routed, new permissions; tests 2, 4, 5, 6 | L | new `/stock-transfers` |
| **23d** | `V22`; sales: branch only, scopes per §7, templates, quick sale, due deliveries, invoices/receipts | L | sales request/response fields |
| **23e** | `V23`; purchasing: stock point on GRN/direct purchase, branch optional, scopes per §7 | M | purchasing fields |
| **23f** | Demo company rebuilt (a central warehouse, a cold-storage warehouse, a manufacturing wing, a Wholesale branch and two shops each with its own stock, one staged transfer in each state); spec amendments; `PROGRESS.md`; docs; module-auditor + definition-of-done-auditor | M | none |

Order: stock points first (23a–b), then transfers (23c) so a branch can be stocked **before** it is the only
place allowed to sell (23d), then purchasing (23e). Rough effort: 8–9 working days, dominated by the mechanical
rename and test fixtures.

## 12. Out of scope

Merging the tables (rejected); a location hierarchy; third-party franchises (customers); inter-branch pricing
or profit transfer (no GL effect); approvals/routing rules (no workflow engine); reservations on requests;
FEFO picking beyond explicit batches and the existing reservation mechanism; per-transfer costing (pooled
in-transit average); distance ranking of warehouses; anything in `web/` or `docs/web/`.

## 13. Tests and the nine

- **2 Ledger reconciliation:** replay equals every balance — including branches and the in-transit warehouse —
  after staged, send, instant and shortage transfers.
- **3 Trial balance:** zero after purchase → warehouse → transfer → branch sale; transfers add no GL entry.
- **4 Concurrency:** two dispatches of the last unit (one wins); two receives of one transfer (one wins);
  request vs cancel; a sale and a transfer-out racing for the last unit at a branch.
- **5 Idempotency:** every transfer command replays its stored response and writes nothing.
- **6 Authorisation negative:** branch A's manager cannot read, request or receive for branch B or a warehouse
  without a grant (404 pattern); a user with a warehouse-only role cannot sell; a branch cashier collects cash
  only at their own branch.
- **7 Immutability:** transfer postings only append; the migration test shows the ledger trigger still fires.
- **9 End to end:** supplier → warehouse (GRN) → staged transfer to a branch → sale at the branch → stock at
  every place, AR/AP and trial balance asserted.
- Raw-SQL-seeded tests for `StockPointQuery` and every new `api/query`/`api/command` method.
- ~90 existing test files change mechanically (fixtures + the renamed field), done inside 23a/23b/23d/23e.

## 14. How the human verifies it by hand

```bash
# 23a — two tables, one read
psql -c "select 'branch' k, count(*) from organization.branch union all select 'warehouse', count(*) from organization.warehouse"
curl -s -H "Authorization: Bearer $T" "$B/stock-points?organizationId=$O" | jq '[.items[] | {kind, code}]'   # branches AND warehouses, no TRANSIT
# 23b — a branch holds stock
curl -X POST $B/inventory/adjustments -H "Idempotency-Key: $(uuidgen)" -H "Authorization: Bearer $T" \
  -d '{"stockPointId":"'$SHOP'","productId":"'$MILK'","quantity":50,"reasonCode":"OPENING_BALANCE"}'
psql -c "select stock_point_id, quantity_on_hand from inventory.stock_balance where product_id='$MILK'"
# 23c — the owner's story
curl -X POST $B/stock-transfers -H "Idempotency-Key: $(uuidgen)" -H "Authorization: Bearer $SHOP_MANAGER" \
  -d '{"mode":"REQUEST","fromStockPointId":"'$CENTRAL'","toStockPointId":"'$SHOP'","lines":[{"productId":"'$MILK'","quantity":120}]}'
curl -X POST $B/stock-transfers/$TR/dispatch ... -H "Authorization: Bearer $WAREHOUSE_USER" -d '{"lines":[{"lineNo":1,"quantity":100}]}'
psql -c "select stock_point_id, quantity_on_hand from inventory.stock_balance where product_id='$MILK'"   # central -100, TRANSIT +100
curl -X POST $B/stock-transfers/$TR/receive ... -d '{"lines":[{"lineNo":1,"quantity":98}]}'              # 2 lost in transit
psql -c "select movement_type, stock_point_id, quantity, reason_code from inventory.stock_movement where source_doc_id='$TR' order by occurred_at"
# 23d — selling picks only a branch
curl -X POST $B/sales-orders/quick-sale ... -d '{"branchId":"'$SHOP'",...}'      # 201, sold from the shop's own stock
curl -X POST $B/sales-orders/quick-sale ... -d '{"branchId":"'$CENTRAL'",...}'   # 409 — not a branch (a warehouse never sells)
curl -X POST $B/sales-orders/quick-sale ... -d '{"branchId":"'$SHOP'","warehouseId":"'$CENTRAL'",...}'   # 400 — there is no such field
```

## 15. Spec deviations (raised here; recorded in `PROGRESS.md` when built)

1. **A branch holds stock** — reverses spec §Organization ("a branch may keep a small store") and the `V2`
   rationale.
2. **Warehouses cannot sell** — reverses the documented "MAIN … sellable direct to a walk-in customer".
3. **Transfers are documents with request/dispatch/receive and an in-transit place** — spec §8.6 "no in-transit
   state in V1" is lifted using the remedy it names (a transit pseudo-warehouse).
The scope hierarchy, the module map and the two master tables are **not** changed.

## 16. Risks

| Risk | Mitigation |
|---|---|
| Wide mechanical rename hides a regression | Additive migrations; every slice ends with the full suite; module-auditor after 23f |
| Roles granted at a warehouse stop selling | Intended; pre-check lists them (§10) |
| Reversing an old warehouse-made delivery | Creation-only checks (R7); explicit test |
| Concurrent dispatch/receive/cancel | Row lock on the transfer + id-ordered balance locks; concurrency IT |
| Pooled in-transit cost blends | Documented; value conserved; revisit per-transfer transit sub-balance only if real data shows drift |
| The web app is broken between slices | A `CONTRACT` thread per slice; old shapes kept until the web adopts each |
| Two places can hold the same id in the stock ledger by confusion | UUIDv7 ids are unique across tables; `StockPointQuery` rejects an id found in neither (and a unit test with both) |

## 17. Open questions

None blocks 23a. Defaults chosen, tell me only if wrong:
1. **No real business data exists yet** (only dev/demo databases) — the plan keeps old documents valid
   regardless, so nothing is lost either way.
2. **A branch may receive goods straight from a supplier** (a shop buying local milk) — allowed. Say if a branch
   should be stocked by transfer only.
3. **Purchasing documents at a warehouse carry no branch** (a central buyer is not a shop). Say if every
   purchase must belong to a branch.

## 18. Build notes (2026-10-14) — as built

What shipped, where it differs from §§1–17, and what the owner should check by hand.

**Schema — edited in place, one new file.** The first build added `V19`–`V23` (ALTERs, renames, a permission copy,
an in-transit backfill); the owner objected — nothing is deployed, so those were deleted and folded into the files
that own the tables, as if the tables had always been this way:
- `V1` — `platform.document_sequence.branch_id` renamed `scope_id` (it always held the organization id).
- `V2` — `branch.allow_negative_stock`; `warehouse` address/phone/email, `is_system`, the one-system-warehouse
  index; `RETAIL` removed from the type CHECK; the long design comment rewritten for the decided model.
- `V3` — the seeded organization's `SYS-TRANSIT` warehouse.
- `V9`, `V11` — `stock_point_id` instead of `warehouse_id` on movement, balance and reservation; `TRANSIT_LOSS`
  reason code; index names follow.
- `V13` — goods receipt and direct purchase carry `stock_point_id`; **no purchasing table has a `branch_id`**.
- `V14` — sales order, delivery and standing order carry **no** warehouse/stock-point column: the branch is the
  stock point.
- `V17__stock_transfer.sql` — the two new transfer tables (the only new file; a new feature's own tables).
No data migration of any kind: permissions are synced at start-up, and nothing existed to back-fill. Local
databases must be rebuilt (the checksums of applied files changed).

**Decisions taken while building (the owner delegated backend trade-offs):**
1. `GET /stock-points` and `GET /inventory/availability` live in `inventory`, not `organization`: they need
   inventory permissions, and `inventory` already depends on `organization` through `StockPointQuery`.
2. `INVENTORY.TRANSFER` is gone, replaced by three permissions: asking, sending and receiving are three
   different jobs, usually done by three different people at two different places.
3. An invoice and the deliveries it bills must belong to the **same branch** (else `DELIVERY_LINE_NOT_FOUND`) —
   one sale, one seller; keeps receivables per branch honest.
4. **Request visibility:** anyone who may request stock anywhere in the organization sees every active,
   non-system stock point as a possible source.
5. No `TRANSFER_ALREADY_FINAL` code: a transition from the wrong state is `TRANSFER_NOT_REQUESTED` /
   `TRANSFER_NOT_DISPATCHED`, which already say what is wrong and cannot apply twice.
6. Pooled in-transit cost: stock in transit is valued at the moving average of the in-transit pool; value is
   conserved, a shortage is written off at that average as `TRANSIT_LOSS`.
7. **Buying belongs to the company.** Purchase order, supplier invoice and supplier payment name neither a branch
   nor a place; a goods receipt and a direct purchase name the stock point where the goods landed (a warehouse, or
   a branch taking them straight in). The ledger entry they post is tagged with the branch when that place is a
   branch (`PurchasingStockPoints.branchOf`), with none for a warehouse; reversals copy the original's tag.
8. A warehouse of type `RETAIL` does not exist: a shop floor is a branch.

**Scope matrix (R3, rules 12/16), proved by `SalesBranchAccessIT` (8), `PurchasingStockPointAccessIT` (7),
`StockPointAccessIT`, `StockTransferIT`, `WarehouseScopedReadIT` (3) and the `*IsolationIT` files:** super admin
and organization admin everywhere; a branch manager only at their own branch (403 to act at another, 404 to read
another's document); a warehouse role sells nothing; a reader reads but cannot act; no role and another
organization see 404. Each service check was mutation-checked (organization scope in place of branch scope,
dropped organization match, dropped permission) and goes red.

**Demo company** (`scripts/demo/load_demo.py`, keys `demo-v2`): three branches that sell (a wholesale branch and
two shops), three warehouses (central, cold, manufacturing wing), opening stock at every place, purchases that
name no branch and one bought straight into a shop, a transfer in every state (received with a shortage, on the
road, asked for, refused, withdrawn, asked-dispatched-received, shop to shop, instant warehouse to warehouse),
sales at every stage, and five users each held at their own branch or warehouse. Checked against a throwaway
database: trial balance 0.0000, the stock ledger replays to the balances (0 mismatches), a rerun creates nothing,
the journal tags are as designed (sales documents and the shop's direct purchase tagged with their branch, the
warehouse receipts and the bill and payment untagged), and the permission probes hold over HTTP.

**Transfer audit fixes (plan 24 has the full audit):** the document now records who dispatched and who received
(`dispatched_by`, `received_by`), refuses a dispatch dated before the request and a receipt dated before the dispatch
(`INVENTORY.TRANSFER_DATE_ORDER`, plus two CHECKs), has pure unit tests for its state machine
(`StockTransferRulesTest`, four mutations each caught), and a test that stock held for a confirmed order cannot be
transferred away.

**Found and fixed on the way:** `MasterDataIdempotencyIT` collided about one run in fifty (its "changed body" for
a fiscal year or a unit conversion was sometimes byte-identical to the first, so the server correctly replayed
it) — the two bodies now come from disjoint ranges; `DeliveryApiIT`'s FEFO fixture used hard-coded calendar dates
and broke the day they came within a reservation's 3-day hold — now relative to today.

**Not done:** the three code audits were launched and died on the weekly rate limit; they run again on the final
code (see `PROGRESS.md`). The stock-transfer audit and the industry-grade review are in plan 24. Nothing in `web/`
was touched.
