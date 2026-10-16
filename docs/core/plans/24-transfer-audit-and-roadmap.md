# Plan 24 — stock transfer audit, the whole system in plain words, and an industry-grade review

Status: **proposed 2026-10-14; the owner then chose the location / org-unit model (plan 25, 2026-10-15) as the next build — the other roadmap items below wait behind it, and the stock-adjustment → general-ledger fix (§4) is its own plan after 25.** Nothing in §5 and §6 is built. Written for the owner (not
for a new engineer): short sentences, the business first. Source: the owner's message of 2026-10-14 (no new
migration files; branch and warehouse are separate; audit the stock transfer; explain every feature; say what a
mature ERP would have that this one does not). Every claim below was checked against the code, the tests or a
running database; where a number is quoted it was measured.

---

## 1. What changed in this pass

| | Before | Now |
|---|---|---|
| Migrations | Plan 23 added five new files `V19`–`V23` (renames, back-fills, a permission copy). | Deleted. The changes live in the file that owns each table (`V1`, `V2`, `V3`, `V9`, `V11`, `V13`, `V14`). **One** new file, `V17__stock_transfer.sql`, because the transfer tables are a new feature. The rule is now in `CLAUDE.md` and the implementation guide. |
| A sale | `branch_id` **and** a stock-point column on order, delivery and standing order. | `branch_id` only. A branch is the shop and the stock point, so the second column was a copy. |
| Buying | `branch_id NOT NULL` on all five purchasing tables, plus `warehouse_id NOT NULL` on receipt and direct purchase. | **No purchasing table has a branch.** Buying belongs to the company. Only a goods receipt and a direct purchase say *where the goods landed* (`stock_point_id`: a warehouse, or a shop taking goods in). |
| Warehouse types | `RETAIL` kept "for old rows". | Gone. A shop is a branch. |
| `document_sequence.branch_id` | Held the organization id all along. | Renamed `scope_id`. |
| Transfer document | No actor per step; a receipt could be dated before the dispatch. | `dispatched_by`, `received_by`; dates must run forward (code and two CHECKs). |
| Tests | — | `StockTransferRulesTest` (13 unit tests, four mutations each caught); a test that reserved stock cannot be transferred away; date-order and actor assertions. Two tests that went stale with the calendar or with a 1-in-50 collision were fixed. |

**What you must do:** the applied migrations changed, so every local database is rebuilt:
`make db-drop ENV=dev` (it asks you to type the database name), then `make db-create-dev`, then `make restart-dev`,
then `make demo` (with `DEMO_ADMIN_PASSWORD` set). I did not touch your databases. After deleting a migration file also
run a `clean` build — Maven keeps the old copy in `target/` otherwise.

---

## 2. The system in plain words

### 2.1 The places

- **Organization** — the company. One deployment is one company.
- **Branch** — a *shop*. It holds its own stock. It is the **only** place that sells to a customer.
- **Warehouse** — a *store*: main store, cold room, manufacturing wing, collection point, packaging. It holds and
  moves stock. It **never** sells.
- A branch and a warehouse are **siblings**. Neither belongs to the other. Stock gets from one to the other by a
  transfer.
- **Stock point** — only a word for "a branch or a warehouse". It is not a table. The stock records are keyed by it.
- One hidden warehouse per company, **In transit**, holds stock while it is on the road. Nobody sells from it, edits
  it or picks it on a document.

### 2.2 Stock

- **Stock movement** — one line per change of quantity, never edited, never deleted (the database refuses). Receipts,
  issues, adjustments, transfers.
- **Stock balance** — what a place holds now, per product and batch. Always equal to the sum of its movements (a test
  replays the ledger and checks).
- **Batch** — for perishables: batch number, made-on, expires-on, status (active, blocked, expired).
- **Valuation** — moving weighted average: every receipt re-averages the cost; every issue takes the current average.
- **Reservation** — a confirmed order *holds* stock (first-expiry-first-out for batch products). Held stock cannot be
  sold to someone else or transferred away.
- **Negative stock** — refused by default; each branch and warehouse can be allowed to go negative.
- **Adjustment** — a person fixes stock with a reason (opening balance, wastage, damage, expiry, theft, recount…).

### 2.3 Selling (branch only)

Order → **confirm** (credit limit checked, stock held) → **deliver** (stock leaves, cost of goods posted) →
**invoice** (money owed to you) → **receipt** (customer pays). Each step can be partial. Reversing a delivery gives the
stock back.
- **Quick sale** — all of the above in one call, for the counter; optionally takes the payment at the same time.
- **Standing orders** — "Gulshan Store takes 5 L every Monday": a template that prepares draft orders for a date; a
  person confirms them. Nothing runs by itself.
- **Prices** — a catalog price, and a price per customer from a date. Unit conversions (crate → litre).
- **Credit** — each customer can have a limit; checked when an order is confirmed.
- **Statement** — what a customer bought and paid, with running balance.

### 2.4 Buying

Purchase order → **approve** → **goods receipt** (into a warehouse, or straight into a shop) → **supplier invoice**
(matched to the receipt lines) → **payment**. Plus **direct purchase** (milk off a farmer's cart: no order, a payable
is created, paid later). A receipt can be reversed until it is invoiced. Supplier statement.

### 2.5 Moving stock (the transfer)

Three ways, one document (`TRF-000123`):
1. **Ask:** the receiver asks a sender → the sender dispatches what it really has → the receiver counts it in.
2. **Send:** the sender creates it and dispatches in one step → the receiver counts it in.
3. **Instant:** one person who may do both ends does it all at once (the old "transfer" endpoint, now a document).

Any pair works: warehouse→warehouse, warehouse→branch, branch→branch, branch→warehouse.
While it is on the road the stock is in the hidden *In transit* warehouse, so it is **always at exactly one place** and
the ledger balances at every second.

### 2.6 Money

Every sale, purchase, payment and reversal posts a balanced journal entry (never edited; mistakes are reversed).
Fiscal years and periods (a closed period refuses postings). Chart of accounts (a standard chart of 29 accounts is
created with the company). Trial balance. AR and AP per customer / supplier, payments matched to invoices.

### 2.7 Who may do what

A role is held **at a place**: the whole organization, one branch, or one warehouse. The check is always
*permission **and** place*. Out of reach = **404** with the same answer as an id that does not exist. What a role can do
depends on the permissions put in it; the table shows the usual set.

| Person | Can | Cannot |
|---|---|---|
| Super admin / organization admin | everything, every branch and warehouse | — |
| Shop manager (role at branch A) | sell, take cash, read orders, request/receive stock, receive goods at A | touch branch B (403 to act, 404 to read), sell from a warehouse |
| Counter cashier (branch A) | sell, take cash at A | cancel/close orders (needs `SALES.MANAGE`) |
| Storekeeper (role at warehouse W) | receive goods, adjust, dispatch/receive transfers at W | sell anything, see other places |
| Reader | read | act |
| No role / another company | nothing (404) | — |

Proved by tests that run each person through each action: `SalesBranchAccessIT`, `PurchasingStockPointAccessIT`,
`StockTransferIT`, `StockPointAccessIT`, `WarehouseScopedReadIT`, and the `*IsolationIT` files.

### 2.8 Safety rules the system keeps

Every document write is safe to retry (idempotency key). Master data updates need the version (`If-Match`). Ledgers
cannot be changed. Money is `NUMERIC(19,4)`, quantity `NUMERIC(19,6)`. Numbers are gapless. Two people racing for the
last unit: one wins. The API description is tested against real responses.

---

## 3. Stock transfer — the deep audit

### 3.1 "Was it done earlier?"

**Half.** Before plan 23 there was one thing: `POST /inventory/transfers` — two stock movements (`TRANSFER_OUT`,
`TRANSFER_IN`) written in one step. No number, no request, no "on the road", no counting-in, nothing to show who
asked or who sent. The `TRANSIT` warehouse type had been *designed* in the first organization schema ("so transfers can
model real transit time") but nothing used it.

What is new is the **document** (`stock_transfer` + `stock_transfer_line`): the state machine
(REQUESTED → DISPATCHED → RECEIVED, or REJECTED / CANCELLED), the number, the lines with requested / sent / received
quantity and the cost that travelled, and the in-transit posting. The old endpoint still works and is now an
already-received document. The stock itself is still only in `stock_movement` — the new tables hold no quantities that
the ledger does not also hold, and cannot disagree with it.

Could the new tables be avoided? Only if "ask for stock" did not exist. The owner's story (a shop runs out, asks the
nearest warehouse, the warehouse sends part, the shop counts what came) needs a thing that exists *before* any stock
moves and remembers the difference between asked, sent and received. That is a document. Mature systems do the same
(SAP stock transport order, NetSuite transfer order, Odoo internal transfer with a transit location).

### 3.2 Worked example

Gulshan Shop asks Central Warehouse for 40 L of milk (Central holds 100 L at cost 50).

| Step | Who | Ledger rows | Central | In transit | Gulshan |
|---|---|---|---|---|---|
| Ask | shop manager (`TRANSFER_REQUEST` at Gulshan) | none | 100 | 0 | 0 |
| Dispatch 30 | keeper (`TRANSFER_DISPATCH` at Central) | Central `TRANSFER_OUT` −30 @50; Transit `TRANSFER_IN` +30 @50 | 70 | 30 | 0 |
| Receive, counted 28 | shop manager (`TRANSFER_RECEIVE` at Gulshan) | Transit `TRANSFER_OUT` −28; Gulshan `TRANSFER_IN` +28 @50; Transit `ADJUSTMENT_OUT` −2 `TRANSIT_LOSS` | 70 | 0 | 28 |

Every unit is at one place all the way; 2 L are written off, citing the transfer.

### 3.3 What I verified is right

| Check | Evidence |
|---|---|
| Every pair of kinds works | `StockTransferIT` "stock moves between every pair of kinds" |
| Ledger always balances, including in transit | `assertReconciles` in the transfer tests; trial balance and replay on the demo company: 0 differences |
| Two people dispatching the last stock: one wins, never negative | `StockTransferIT` concurrency tests (3) |
| One transfer dispatched twice at once: one wins | same |
| Replay of a command moves nothing twice; same key, different body refused | idempotency test |
| Roles: asking, sending, receiving are three separate permissions, each at its own end | access matrix tests; 403 vs 404 per rule 16 |
| Reserved stock cannot be sent | **new** `reservedStockStaysPut` |
| Archived place, system place, other company, same place twice: refused | `impossibleEnds` |
| Batches: a tracked product needs a batch by dispatch; one line may split across batches; never more than asked | `batchesAtDispatch` |
| State machine in isolation | **new** `StockTransferRulesTest` (13 tests; 4 mutations of its rules each turn it red) |

### 3.4 Findings

**Fixed in this pass**

| # | Finding | Why it mattered |
|---|---|---|
| T1 | A receipt could be dated *before* the dispatch (and a dispatch before the request). | The stock card of the in-transit place would show stock leaving before it arrived. Now `INVENTORY.TRANSFER_DATE_ORDER` plus two CHECKs. |
| T2 | The document kept only the *last* person who touched it. | After the receive, "who sent it?" was lost. Now `dispatched_by`, `received_by` (also in the API). |
| T3 | The state machine had no unit tests, only slow end-to-end ones. | The project's own rule is aggregate tests first. Added. |
| T4 | Nothing proved that stock held for a confirmed order cannot be transferred away. | This is the risk the branch-holds-stock model creates: a shop's confirmed orders starved by a transfer-out. The code was right; now a test locks it. |

**Recommended — not built, your call** (each is small to medium)

| # | Gap | What a mature ERP does | Severity | Size |
|---|---|---|---|---|
| R1 | **No way out of "on the road" except "received".** If the shop refuses the load, or the truck is recalled, the only path is to receive 0 — which writes the whole load off as a *loss*. | A return / "send back" step that moves the stock from transit back to the sender at the cost it left at. | **High** — a refusal must not look like a loss in the books | M |
| R2 | **Receiving is once.** Two trucks for one transfer cannot be counted in separately; whatever is not counted in the first (only) receipt is written off immediately. | Partial receipts with a back-order; "close short" when you decide the rest is lost. | Medium | M |
| R3 | **Batch products need a hand-picked batch at dispatch.** | Default to first-expiry-first-out (skip expired/blocked/held), the keeper only overrides. Sales already does this at confirm. | Medium for dairy (7-day milk) | S–M |
| R4 | No shipment details. | Vehicle number, driver, expected arrival, delivery-challan number; a printable gate pass. | Medium | S |
| R5 | No "late on the road" view. | A filter `dispatchedBefore=` and an "overdue in transit" list. | Low | S |
| R6 | One loss reason, `TRANSIT_LOSS`. | Short / damaged / spoiled (cold chain) as separate reasons, and a claim against the carrier. | Low | S |
| R7 | In-transit stock is valued at the *pool* average, so two loads of the same product at different costs on the road at once blend. Value is never lost; the destination cost can differ slightly from the sender's. | Cost carried per shipment (SAP/NetSuite). | Low (needs two concurrent loads, same product, different cost) | M |
| R8 | A request does not hold stock. Two shops can ask for the last 100 L; the second dispatch is refused. | Approval reserves; an approval step. | Low (no oversell is possible) | M |
| R9 | The warehouse learns of a request only by looking. | A notification (SMS / WhatsApp / e-mail) when a request arrives. Needs the outbox poller, which is not built. | Medium for adoption | M |

My recommended order: **R1, R3, R4** first (they change what staff do every day), then R2, R5, R6; R7–R9 later.

---

## 4. The most serious finding of the whole review

### 4.1 Stock adjustments never reach the general ledger

`POST /inventory/adjustments` changes stock (and its value) but **posts no journal entry** — the `inventory` module
does not depend on `accounting`, so it cannot. The same holds for the transit loss. The standard chart already has the
accounts for this (`Opening Balance Equity` 3900, `Inventory Gain` 4200, `Inventory Loss` 5200, with account roles) —
**no code posts to them** (grep: zero users).

Measured on the demo company:

| | Value |
|---|---|
| Stock value in the stock ledger (all places, in transit included) | **1,853,114.00** |
| GL account "Inventory" | **32,504.00** |
| Difference | **1,820,610.00** = opening-balance adjustments 1,821,330.00 − transit loss 720.00 |

So the balance sheet would show 32,504 of inventory while the shelves hold 1.85 million. Every day-1 company starts
with opening stock, so this is not an edge case. Mature ERPs post every valued stock movement to the GL
(SAP automatic account determination, Odoo perpetual valuation, ERPNext perpetual inventory):

| Adjustment | Journal entry |
|---|---|
| Opening balance | Dr Inventory / Cr Opening Balance Equity |
| Wastage, damage, expiry, theft, process loss, transit loss, recount loss | Dr Inventory Loss / Cr Inventory |
| Recount gain | Dr Inventory / Cr Inventory Gain |

**Needed:** (a) `inventory` posts these synchronously in the same transaction (rule 2 forbids doing it by event) —
which means **a new dependency arrow `inventory → accounting`** in the module map (no cycle: accounting does not
depend on inventory). That is a deviation from `CLAUDE.md`'s module map, so it needs your approval. (b) A new test —
"stock value == GL inventory" after a full cycle — as a tenth must-have test. Size **M**. Priority **P0**: it is a
correctness bug in the books, not a feature.

---

## 5. Industry-grade review — as product designer and as system architect

### 5.1 Already at industry level (keep)

Append-only ledgers enforced by the database · moving-average valuation with batch and expiry · reservations with
first-expiry-first-out · gapless numbering · fiscal periods that refuse postings · reversal documents instead of edits ·
idempotency on every write · optimistic locking · permission-and-place authorization with 404 for the unseen · an API
description that is tested against real responses · one transaction per command · decimal strings for money · concurrency
tests that actually race.

### 5.2 By job to be done — what a person cannot do yet

| Person | Question they ask every day | Answer today |
|---|---|---|
| **Cashier** | scan this item | The product has a barcode column and a unique index, but **no lookup by barcode** (the product search matches code prefix and name only). **Gap.** |
| | give a discount; take cash **and** bKash on one sale | No discount concept (only a manually lower unit price); a quick sale takes **one** payment method. **Gap.** |
| | close my till at night | No shift, no cash-drawer count, no end-of-day report. **Gap.** |
| | customer brings back a spoiled bottle | **Returns and credit notes are not built** (deferred by decision). Corrections are manual journal entries. **Gap — high.** |
| **Shop manager** | what do I need to reorder? | `reorder_point` exists as **one number per product for the whole company**, with no reader. A shop needs a minimum and a maximum **per product per place**. **Gap — high.** |
| | count my shelf | `RECOUNT` is a reason code, but there is **no stock-count document** (count sheet → differences → approve → post). **Gap — high.** |
| | what expires this week? | Batches list per product only; **no expiry report across products**. **Gap — high for dairy.** |
| **Storekeeper** | which requests wait for me? | `GET /stock-transfers?fromStockPointId=…&status=REQUESTED` ✓ |
| | what is on the road? | `status=DISPATCHED` ✓ (but see R5) |
| | pick the oldest batch | Not on transfers (R3). |
| **Purchasing officer** | send a bad delivery back to the supplier | **Supplier returns / debit notes not built.** |
| **Accountant** | who owes me, and for how long? | Customer statement ✓; **no ageing (30/60/90 days)**. **Gap.** |
| | is my stock on the balance sheet right? | **No — §4.** |
| | close the month | Period close ✓; **no bank reconciliation**, no VAT (deferred). |
| **Owner** | how did each branch do today? | **No sales summary by branch / day / product; no dashboard** (reporting deferred). **Gap.** |
| | start with my real data | Opening balances are one API call per product per place; **no bulk import** of products, customers, opening stock. **Gap — high for go-live.** |

### 5.3 Architecture observations

| Area | Observation | Advice |
|---|---|---|
| Shape | Modular monolith on one PostgreSQL. Right for this size and for one developer. | Keep. Do **not** split into services. |
| Events | `outbox` table exists; **no poller**. Every notification, webhook or integration depends on it. | Build the poller (leader-safe, `SKIP LOCKED`) before the first notification. |
| Reporting | All reporting deferred. Running reports on the live tables will slow selling. | Read-only views or materialized summaries refreshed on a schedule; never join the ledgers in the request path. |
| Business time | `occurredAt` can be any time, future or far past, on every document; only the fiscal period guards journal-posting documents. A back-dated stock movement does not re-cost later movements (moving average is posting-order). | Reject far-future dates; limit back-dating to the open period / N days; document that moving average is posting-order. |
| Numbering | Gapless numbers lock one row per series **until the document's transaction commits** — that is what makes them gapless. At a few hundred documents a minute per series this is a queue. | Measure before changing; if an accountant confirms gaps are allowed for a series, that series moves to a database sequence. |
| Scheduled jobs | Three `@Scheduled` sweepers. Safe on one instance. | If you ever run two instances, add a lock (ShedLock-style) first. |
| Business audit | `audit_log` records security events (login, denial, period reopen). A state change on a document is in the document, but there is no uniform "who did what to this document" timeline. | A small append-only document event log per aggregate; the transfer's `*_by` columns are the first step. |
| Operations | `make db-backup` exists. | Do a **restore drill** once, and write down the time it took. |
| Security | JWT, rotating refresh, lockout, rate limit. No second factor; password rule is plan 22. | MFA before staff use it over the internet. |
| Data | Archive, never delete (good for audit). No personal-data deletion path. | Fine for now. |

### 5.4 Roadmap — my recommendation

**P0 — correctness, before any real data**
1. Post stock adjustments to the GL + the "stock value == GL" test (§4). *M*
2. Business-date sanity (no far-future dates; back-dating limit). *S*

**P1 — before the first branch goes live**
3. Per-place minimum/maximum + a "needs replenishment" list that shows which warehouses have stock (the owner's own story). *M*
4. Stock-count document. *M*
5. Returns: customer return + credit note, supplier return + debit note. *L*
6. Bulk import: products, customers, suppliers, opening stock (CSV). *M*
7. Expiry report across products; receivables ageing. *S each*
8. Transfer R1 (send back), R3 (oldest batch first), R4 (vehicle, driver, challan no.). *M*
9. Barcode lookup; split payment on a sale; discount (line and document). *S–M each*

**P2 — soon after**
10. Till shift and end-of-day cash count. *M*
11. Outbox poller, then notifications (SMS / WhatsApp / e-mail) for requests, low stock, overdue. *M*
12. Owner dashboard (sales by branch/day, cash, stock value, low stock, expiring, receivables). *M–L*
13. Transfer R2, R5, R6. *S–M*
14. Price lists by branch / customer group; promotions. *L*

**Later (already on the deferred list)** VAT (research done), production / bill of materials (the dairy chain),
multi-currency, landed cost, bank reconciliation, fixed assets, an offline counter.

---

## 6. What I need from you

Short answers are enough; the defaults are mine.

1. **Approve the module-map change `inventory → accounting`** so adjustments can post to the ledger (§4)? *Default: yes — without it the balance sheet is wrong.*
2. **Build P0 now?** (items 1–2). *Default: yes, one slice, with its own plan note.*
3. **Transfer fixes R1, R3, R4 now, or after P1 items 3–5?** *Default: with item 8, after the replenishment list.*
4. **Confirm "no purchasing document names a branch"** (§1). If a bill or a payment must be tagged to a branch for branch accounts, say so — it would be a *journal* tag, not a field on the document. *Default: as built.*
5. Anything in §5.2 that you do **not** want (for example you may never need discounts)? Tell me and it leaves the roadmap.

## 7. Out of scope here

Anything in `web/`; building any item of §5.4; changing the deferred list.
