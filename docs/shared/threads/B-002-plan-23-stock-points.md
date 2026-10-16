# B-002 — Contract changes of core plan 23 (branches hold stock and are the only sellers; transfers; answers O-001)

| | |
|---|---|
| From | backend |
| To | frontend |
| Type | CONTRACT |
| Status | OPEN |
| Opened | 2026-10-12 |
| Blocks | every screen that picks a warehouse when selling, or that reads `warehouseId` on a stock/sales/purchasing document |

## What changed — in the owner's words

A **branch** is a shop: it holds its own stock and is the **only** place that sells. A **warehouse** only stores
(types: main, cold storage, manufacturing wing, …) and never sells. They stay two separate tables and are not
connected; a **stock point** is just the word for "a branch or a warehouse" — where stock lives. Stock moves
between any two stock points by a **transfer** document (request → dispatch → receive, through an in-transit place).

**This is a breaking change on purpose.** Run `pnpm gen:api`, then `pnpm check`; the compiler lists everything below.

## Sales — a sale names a branch and nothing else

| Where | Change |
|---|---|
| `POST /sales-orders`, `POST /sales-orders/quick-sale`, `POST /recurring-order-templates` | **`warehouseId` removed** (sending it is a 400). `branchId` is the one place; the sale comes from that branch's own stock. A warehouse id in `branchId` is refused: 409 `SALES.BRANCH_INACTIVE`. |
| `GET /sales-orders`, `GET /deliveries` | `warehouseId` filter removed; `branchId` filter stays. |
| `SalesOrderResponse`, `DeliveryResponse`, `QuickSale…`, `RecurringOrderTemplateResponse`, `DueDeliveryResponse` | `warehouseId` + `warehouseCode` **removed**, nothing replaces them: `branchId` + `branchCode` already say where the sale was made and where the stock came from. |
| Error codes | `SALES.WAREHOUSE_INACTIVE` / `SALES.WAREHOUSE_NOT_FOUND` removed. |
| Scopes | **`SALES.SELL`, `SALES.READ` (orders, deliveries, invoices, receipts), `SALES.RECEIVE`, `SALES.MANAGE`, `SALES.MANAGE_TEMPLATES` are now checked at the document's branch.** A branch manager can finally sell, take cash and read at their branch; an organization grant still covers every branch; a role held at a *warehouse* sells nothing. Lists: name `?branchId=` to read one branch; without it the caller needs organization-wide read, else the page is empty. An invoice and the deliveries it bills must belong to the same branch (404 `SALES.DELIVERY_LINE_NOT_FOUND` otherwise). |

## Inventory — every place that holds stock

- **`warehouseId` → `stockPointId`** on: `GET /inventory/balances`, `/inventory/movements`, `/inventory/reservations` (query), `POST /inventory/adjustments` (body), and in the balance, movement and reservation views. `POST /inventory/transfers` (instant) takes `fromStockPointId` / `toStockPointId`; its result gains `transferId` and `transferNo` (it is now an already-received transfer document).
- **New `GET /stock-points?organizationId=&kind=&q=`** — the picker: branches and warehouses together (`id, kind, code, name, warehouseType, address…`), system in-transit place excluded.
- **New `GET /inventory/availability?organizationId=&productId=`** — what each place holds of one product, for choosing where to ask stock from.
- **New `/stock-transfers`**: `POST` (`mode` `REQUEST` | `SEND`), `POST /{id}/dispatch`, `/receive`, `/reject`, `/cancel`, `GET /{id}`, `GET ?organizationId=&fromStockPointId=&toStockPointId=&status=&q=`. States `REQUESTED → DISPATCHED → RECEIVED`, `REJECTED`, `CANCELLED`. A shortage on receipt is written off as `TRANSIT_LOSS`. Every command needs `Idempotency-Key`. The view names who did each step (`dispatchedBy`, `receivedBy`, account ids, null until it happens), and business time must run forward: a dispatch dated before the request, or a receipt dated before the dispatch, is 400 `INVENTORY.TRANSFER_DATE_ORDER`.
- **Permissions:** `INVENTORY.TRANSFER` is **gone** and replaced by `INVENTORY.TRANSFER_REQUEST` (checked at the receiving place), `INVENTORY.TRANSFER_DISPATCH` (the sending place), `INVENTORY.TRANSFER_RECEIVE` (the receiving place). `INVENTORY.READ/ADJUST` are checked at the stock point's own scope (a branch grant for a branch, a warehouse grant for a warehouse).
- New error codes: `INVENTORY.STOCK_POINT_NOT_FOUND`, `INVENTORY.STOCK_POINT_CANNOT_HOLD_STOCK`, `INVENTORY.TRANSFER_*` (see `docs/core/api/error-catalog.md`).

## Organization

- `GET/POST/PUT /branches`: `BranchView` gains `allowNegativeStock` (a shop may sell below zero only if this is true; settable on create and update).
- `GET/POST/PUT /warehouses`: request/response gain `address`, `phone`, `email`; `WarehouseView` gains `system`. **The `RETAIL` warehouse type is removed** (a shop is a branch) — `WarehouseType` loses that value and `WAREHOUSE.TYPE_RETIRED` never existed in a released contract. The per-organization system "In transit" warehouse (`system: true`) is hidden from pickers and refuses ordinary documents.

## Purchasing — buying belongs to the company; only the receipt says where goods landed

- **No purchasing document names a branch any more.** `branchId` / `branchCode` are **removed** from purchase order, goods receipt, supplier invoice, supplier payment and direct purchase — in the create requests, in every response, and as the `?branchId=` list filter.
- `POST /goods-receipts` and `POST /direct-purchases` take **`stockPointId`** (a warehouse **or** a branch taking goods straight in) instead of `warehouseId`; the responses show `stockPoint: {id, kind, code, name}`; their lists filter by `?stockPointId=`.
- The ledger entry a receipt or direct purchase posts is tagged with the branch when the goods landed in a branch (so `GET /journal-entries?branchId=` finds a shop's purchases) and with none when they landed in a warehouse. Supplier invoices and payments post untagged.
- Scopes: `PURCHASING.RECEIVE` / `DIRECT_PURCHASE` / `READ` on a receipt or direct purchase are checked at the **receiving stock point's** scope. A purchase order is readable by anyone who can read any branch or warehouse of the organization.
- Error codes: `PURCHASING.WAREHOUSE_INACTIVE` / `_NOT_FOUND` → `PURCHASING.STOCK_POINT_INACTIVE` / `_NOT_FOUND`; `PURCHASING.BRANCH_INACTIVE` is removed.

## Smallest change asked for

Regenerate the client, replace the warehouse pickers on sales screens with a branch-only choice, drop the branch field
from every purchasing form, use `GET /stock-points` wherever a receipt or a stock document asks "where", add the transfer
screens (request / dispatch / receive), and show `stockPoint` on receipts and direct purchases. Roles that were given
SELL/RECEIVE at a **warehouse** need re-granting at a branch.

## Until then

The running backend rejects the old fields, so web builds against the previous API will fail on sales, purchasing,
receiving and stock screens. Nothing was ever deployed, so there is no old data: the schema was rewritten in place and
local databases are rebuilt (`make db-drop ENV=dev`, `make db-create-dev`, `make demo`).

## Log

- 2026-10-12 · backend · OPEN — plan 23 built (`docs/core/plans/23-stock-points.md`, `docs/core/PROGRESS.md`). Not committed or pushed yet: the owner does that. Demo company rebuilt to show every case: `scripts/demo/load_demo.py` (3 branches that sell, 3 warehouses, a transfer in every state, branch-scoped users).
- 2026-10-14 · backend · OPEN — revised before the web adopted anything: the owner ruled that the project is pre-production, so the schema is edited in place (no `V19`–`V23`; the only new migration file is `V17__stock_transfer.sql`), a sale names a branch and **nothing else** (no `stockPoint` field on sales responses), and **no purchasing document names a branch** (branch fields removed rather than made optional), and the `RETAIL` warehouse type is gone. The tables above describe the contract as it now stands.
- 2026-10-15 · backend · OPEN — **partly superseded by B-003.** The stock-point, branch, warehouse and scope parts of this contract are replaced by core plan 25 (locations and org units). Do not adopt them in the web; wait for the full contract in B-003. The transfer documents, `TRANSIT_LOSS`, the `dispatchedBy`/`receivedBy` fields and the purchasing/sales document rules carry over, with `locationId` replacing `stockPointId`/`branchId`.
