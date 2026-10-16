# O-001 — A branch and a warehouse are the same kind of place; documents must name only one

| | |
|---|---|
| From | owner (written up by the frontend session) |
| To | backend · frontend · owner |
| Type | QUESTION |
| Status | ANSWERED — the owner decided (see the log): two separate tables; built as core plan 23 (B-002); reshaped by core plan 25 (B-003) |
| Opened | 2026-10-12 |
| Blocks | branch managers cannot sell or receive; every stock document asks for two places |

## The problem, as the owner put it

- A **branch is a shop**: products sit on its shelves and are sold from there. Stock inside a branch is
  still stock — the same products, counted the same way.
- A **branch and a warehouse are the same kind of thing**: a place where stock is held, received, moved
  and sold. A product is sold **from a branch or from a warehouse — never from both at once**.
- So a document must name **one place**. Today every sales order, delivery, quick sale, purchase order,
  goods receipt and direct purchase demands a branch **and** a warehouse, and the user has to pick both.
- A **branch must not need a warehouse** behind it to be able to hold or sell stock.
- A branch manager must be able to sell and receive at their branch; a warehouse manager at their
  warehouse — each only at their own place.
- And the owner's follow-up question: *if a branch and a warehouse can do the same things, why are there
  two tables?*

## How the system is built today (facts, not opinions)

| | Branch | Warehouse |
|---|---|---|
| Table | `organization.branch` | `organization.warehouse` |
| Own data | code, name, address, phone, email | code, name, type (`MAIN`, `RETAIL` shop floor, `COLD_STORAGE`, `PRODUCTION`, `PACKAGING`, `TRANSIT`, `QUARANTINE`, `COLLECTION_POINT`), allow-negative-stock |
| Holds stock | **no** — the stock ledger, balances and reservations are per warehouse only | yes |
| Link between them | none, by an earlier owner decision (`V2__organization.sql`, `Warehouse.java`: "a warehouse never belongs to a branch") | — |
| Role in the original design | *whose* sale / money / books it is; where staff work | *where* the stock physically is |
| On documents | `branch_id NOT NULL` on sales order, delivery, sales invoice, customer receipt, standing order, purchase order, goods receipt, supplier invoice, supplier payment, direct purchase (`V13__purchasing.sql`, `V14__sales.sql`) | `warehouse_id NOT NULL` on the stock documents |
| Permissions | a grant on a branch reaches only that branch | stock actions are checked at warehouse scope; a branch grant does **not** reach any warehouse (`OrganizationScopeHierarchy`) |

So: a shop cannot hold stock, every stock document needs both places, and a branch-scoped user cannot
move stock at all.

## Rejected: a hidden "store" warehouse per branch

The frontend session started building this on 2026-10-12 without agreeing it first: every branch would get
a system-created warehouse holding its stock. **The owner rejected it** — a branch must not need a warehouse.
It was reverted the same day; nothing was committed and no database was migrated (all three databases are
still at migration 16).

## The decision the owner has to make

### Option A — one thing: a **Location** (recommended by the frontend session)

Branch and warehouse become one concept with a **kind** (shop, warehouse, cold storage, production, …).
- Every document names **one location**. Stock is held at, moved between and sold from any location.
- Users are given roles at a location; a shop manager works at their shop, a warehouse manager at theirs.
- Money documents (invoice, receipt, payment) record the location they belong to.
- Matches how the business thinks; no screen ever asks for two places again.
- **Cost:** the largest change — the two tables become one, permissions (scope types), every document,
  every screen, and a data migration of existing branches and warehouses.

### Option B — keep both, with separate jobs

- A **branch** is only *whose* sale or money it is (a profit centre). It never holds stock.
- **Stock always lives in a warehouse**; a shop's shelves are a warehouse of kind "shop floor" (`RETAIL`).
- A stock document names the **warehouse**; the branch is optional.
- **Cost:** smaller (mostly making `branch_id` optional and the screens simpler), but staff still see two
  concepts, and a branch manager needs warehouse grants to sell.

### The one question that decides it

**Does a branch ever exist without stock** — an office that only takes orders or handles money?
- **No** → option A.
- **Yes** → option B is the safer fit.

## Once the owner decides

1. The backend writes `docs/core/plans/NN-…md` for the chosen option (schema, migration of existing data,
   permissions, error codes, tests, how to verify by hand) and the owner approves it **before** any code.
2. The backend builds it and opens a `CONTRACT` thread for the API changes.
3. The frontend adopts it: one place choice in every form, stock pages listing every place, permissions
   following the new scopes.

## Log

- 2026-10-12 · frontend · OPEN — raised from the owner's question; no change made.
- 2026-10-12 · frontend · UPDATED — the owner explained the model (a branch is a shop holding stock; branch
  and warehouse are the same kind of place; one place per document; a branch must not need a warehouse).
  A "store per branch" design was started without agreement, rejected by the owner and reverted. Options A
  and B written up; waiting for the owner's choice.
- 2026-10-12 · backend · ACKNOWLEDGED — read and verified against the code (82 files mention `branch_id`/`branchId`, 66 `warehouse_id`/`warehouseId`; `OrganizationScopeHierarchy` makes them siblings by an earlier owner decision). Backend view: option A, with the "does a branch exist without stock" question answered inside the model — a Location has a *kind*, and only kinds that allow stock can be named on a stock document; an office is a Location that cannot hold stock, so money documents still name one place and nothing is lost. Existing ids are kept (branch and warehouse ids move into the one table unchanged), so no document, sequence or permission row has to be rewritten to point somewhere new. Waiting for the owner's choice before a plan or any code; backend does plans 22a–22d meanwhile.
- 2026-10-12 · owner (recorded by backend) · DECIDED — the owner's answer, in their words: branch and warehouse are
  "the same system"; transfers branch↔branch, warehouse↔warehouse, branch↔warehouse; both sit under the
  organization and under nothing else; **a warehouse cannot sell to a customer — only a branch sells**; a
  branch requests stock and it comes from a warehouse; **a branch has its own stock management** (a shop
  holds stock and is the main selling point — "like Shwapno"). This is option A (one Location, with a kind),
  with the rule that only a BRANCH may sell. The question "does a branch need a warehouse to store stock?" is
  answered by the audit: today yes (stock exists only per warehouse); after the change no.
- 2026-10-12 · backend · ACKNOWLEDGED — deep audit done; full plan written: `docs/core/plans/23-stock-points.md`
  (model, schema, migration that keeps every id, transfer request→dispatch→receive with an in-transit place,
  permissions at the location, seven slices 23a–23g, tests, hand checks). **No code until the owner approves
  the plan.** Frontend: nothing to do yet; a `CONTRACT` thread will open with each slice.
- 2026-10-12 · owner (recorded by backend) · DECIDED — **supersedes the entry above: NOT a merge.** The owner rejected
  option A (one Location table) and option B as written. Final decision: **branch and warehouse stay two
  separate things, not connected, both directly under the organization.** A branch is the front store: it
  **has its own stock** and is the **only selling point** — when selling, the user selects **only a branch,
  never a warehouse**. A warehouse is a storing point with types (main, cold storage, manufacturing wing, …) and
  **never sells**. Stock moves between any two of them — warehouse→warehouse, warehouse→branch,
  branch→branch, branch→warehouse — and a branch whose stock ended **requests** it from a warehouse (nearest or
  farthest, the person chooses) and the stock is **transferred** from there.
- 2026-10-12 · backend · ACKNOWLEDGED — plan rewritten to match: `docs/core/plans/23-stock-points.md`. Two tables stay;
  a "stock point" (a branch or a warehouse) is only the word for where stock lives — the stock ledger,
  transfers and availability work for both through one published read, `StockPointQuery`. Sales documents
  name a branch only (no warehouse field); a branch role finally authorises selling, receiving cash and moving
  stock at that branch; transfers become a document (request → dispatch → receive, with an in-transit
  warehouse). Additive migrations only: no master data copied, merged or renumbered; no ledger row touched.
  Six slices 23a–23f. **No code until the owner approves the plan.** Frontend: nothing to do yet.
- 2026-10-12 · owner · DECIDED — approved plan 23 and asked for it to be built with the permission scopes checked for super admin, organization admin/manager and branch-only managers.
- 2026-10-12 · backend · ANSWERED — built as slices 23a–23f; every wire change is in `B-002`. Frontend: regenerate the client and follow B-002; resolve this thread once the sales/receiving screens use branch-only selling and `GET /stock-points`.
- 2026-10-15 · backend · ANSWERED — header corrected (it still said OPEN). The decision above was built as plan 23 and then reshaped by plan 25 (`docs/core/plans/25-location-and-org-unit-model.md`, B-003): branch and warehouse become locations with capabilities, under an optional org-unit tree.
