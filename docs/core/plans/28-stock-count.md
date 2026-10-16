# Plan 28 — the stock count: a physical count becomes one document, one set of adjustments, one journal entry

Status: **approved by the owner 2026-10-16 ("go", the four defaults accepted) and built 2026-10-16 — see PROGRESS for the build notes.**

> **Refinements made while building (nothing else differs):** (1) the column is `occurred_at` (not `counted_at`) so the shared document-list keyset works; the API field is `occurredAt` on the count and `countedAt` on the open request. (2) The journal entry keeps the existing source type `STOCK_ADJUSTMENT` (its `source_doc_id` is the count's id); the *movements* carry `source_doc_type = 'STOCK_COUNT'` - no new journal source type was needed. (3) Replacing the sheet touches a `sheet_edited_at` column so the version moves with the lines (inverse collections do not change it), and the line uniqueness constraints are deferred so a replacement can insert before it deletes. (4) Concurrency test uses 8 threads, below the 10-connection pool: a request that holds a connection while waiting on a row lock and then needs a second one (audit, idempotency) starves a bigger pool - a property of the test harness, noted for the next author.
Origin: plan 24 §5.4, P1 item 4 ("stock-count document"). It is the first feature that reuses the seam plan 26 built (`StockJournal` posts a **list** of
movements as **one** entry) and the date rule of plan 27.

**Goal:** a storekeeper counts the shelf, records what they found, and the system turns the differences into stock adjustments and one balanced journal
entry — safely even though sales kept happening while they counted, and with the whole count visible as one auditable document.

**In scope:** the count document (create, prefill, count, preview, post, cancel), posting through the existing adjustment path, a permission, tests, a note
for the web (B-006). **Out of scope:** §8. **Schema:** two new tables (a new feature's own tables, so a new migration file is allowed — CLAUDE.md, Migrations).

## 1. What exists today and why it is not enough

- A recount is a single `POST /inventory/adjustments` per product with reason `RECOUNT`, typed as a **signed delta** ("−3"). The person must work out the
  difference themselves, one line at a time, against a number that changed while they were counting. Nothing says it was a count, nothing groups the
  lines, and each adjustment posts its own journal entry.
- Plan 26 made every adjustment post to the books, so a wrong delta is now a wrong ledger entry — the case for a count that **computes** the difference.

## 2. The design in one paragraph

A **stock count** belongs to one location and has a **counted-at** time (the moment the shelf was looked at — a business date, rule 9) and lines
(*product, optional batch, counted quantity*). The system never asks the user for a difference. At **post** time it computes, per line,
`variance = counted − expected`, where **expected is the book quantity as it stood at counted-at**, replayed from the immutable stock ledger
(`Σ stock_movement.quantity` with `occurred_at ≤ counted_at`). That single choice makes the count correct **without freezing the shelf**: a sale made after
the count started is already in the ledger and does not distort the variance; a sale made before the shelf was looked at is in `expected`. Then
the variances are written as ordinary `ADJUSTMENT_IN` / `ADJUSTMENT_OUT` movements through the **existing** write path, and one journal entry is posted for
the whole count (`StockJournal.post(list)`, plan 26).

## 3. States and rules (an aggregate with behaviour, rule 17)

`DRAFT → POSTED` or `DRAFT → CANCELLED`. Nothing else; a posted count is immutable (corrections are a new count or an adjustment — there are no reversals of counts).

| Rule | Where it lives |
|---|---|
| Only a DRAFT can be edited, posted or cancelled | `StockCount` aggregate methods; a second post is refused (`COUNT_NOT_DRAFT`), never applied twice |
| One line per (product, batch); a tracked product needs a batch; quantity ≥ 0 with quantity scale 6 | aggregate + DB `UNIQUE`/`CHECK` |
| A line with **no counted quantity yet** is "not counted" and is **skipped** at post; an explicit **0** means "I looked and there is none" | aggregate (`counted_quantity` is nullable; the distinction is the point — an uncounted line must never silently become a loss) |
| A count with no counted line cannot be posted | aggregate (`COUNT_EMPTY`) |
| A **gain** needs a cost: the balance's current moving average; if it is zero (a new item found), the line must carry a `unitCost` | service at post (`COUNT_UNIT_COST_REQUIRED`) — the count never invents value |
| Counted-at is a ledger date, so the plan-27 limits apply (not >24 h ahead); posting into a closed fiscal period is refused (test 8) | `BusinessDates` + `PostingService` — **no new code**, they sit on the write path |

## 4. Prefill and variance preview (the part users touch most)

- `POST /stock-counts` accepts `prefill: "ALL_STOCKED"` (every product/batch with a non-zero balance at the location) or `"NONE"` (the storekeeper adds what they scan).
  Prefilled lines start **uncounted**. The sheet therefore also answers "what should be here" — but the response's `expectedQuantity` is shown only when the
  caller holds the preview permission below, so a **blind count** (the count team does not see the book figure) is possible without a second feature.
- `GET /stock-counts/{id}` returns, per line, `expectedQuantity` (replayed as of counted-at), `countedQuantity`, `variance` and its value at the current average cost.
  Computed on read from the ledger — nothing is stored until post, so there is no stale figure to drift.

## 5. Posting — reuse, don't rebuild

1. Lock the location's balance rows for the counted (product, batch) pairs **in `(productId, batchId)` order** — the convention every stock-touching command follows.
2. For each counted line recompute expected-as-of and the variance; zero variances are recorded and skipped.
3. Write each non-zero variance through `InventoryService.writeMovement` (the same method adjustments use: `HOLD_STOCK` is asked for gains, negative-stock policy for
   losses, the location is held against a concurrent archive, the org-unit stamp is taken, the date rule applies), with source document type `STOCK_COUNT` and the count's id.
4. One `StockJournal.post(movements, location)` → **one** entry; a gain posts Dr Inventory / Cr Inventory Gain, a loss Dr Inventory Loss / Cr Inventory (plan 26 policy, reason `RECOUNT`
   by default, or a per-line loss reason such as `WASTAGE`/`EXPIRY`, validated by the existing direction rules).
5. Mark the count POSTED with `posted_at`, `posted_by`, and per line the variance and cost actually booked (a frozen record — the audit trail of what the books were told).

Everything is one transaction (rule 6); posting is idempotent by the document's state and by `Idempotency-Key` (rule 13).

## 6. Authorization and scope

- **`INVENTORY.COUNT`** (new): create, edit, cancel a count and read its sheet — held at the **location**, so a counter at one shop counts that shop only (rule 12/16: out-of-scope is a 404).
- **Posting additionally needs `INVENTORY.ADJUST`** at the location: posting *is* a batch of adjustments, so the person who may adjust stock approves the count; no second approval concept is invented.
- **Seeing the book quantity** (`expectedQuantity`, variance) needs `INVENTORY.ADJUST` — the blind-count lever above.
- Capability (rule 18): none needed to count; the arrival of gains is checked at post by the existing `HOLD_STOCK` rule.

## 7. Schema (new migration `V18__stock_count.sql`; plan 25/27 columns untouched)

```
inventory.stock_count      id uuid PK DEFAULT uuidv7(), organization_id, count_no varchar(30) UNIQUE (organization_id, count_no),
                           location_id uuid NOT NULL, org_unit_id uuid (stamped at creation, rule 19), status varchar(12) CHECK IN ('DRAFT','POSTED','CANCELLED'),
                           counted_at timestamptz NOT NULL (rule 9), memo varchar(500), posted_at, posted_by, created_*/updated_*, version bigint
inventory.stock_count_line id, stock_count_id FK, line_no smallint, product_id, batch_id NOT NULL DEFAULT nil sentinel,
                           counted_quantity numeric(19,6) NULL CHECK (>= 0), unit_cost numeric(19,4) NULL, reason_code varchar(30) NULL,
                           booked_variance numeric(19,6) NULL, booked_unit_cost numeric(19,4) NULL,   -- filled at post, never changed after
                           UNIQUE (stock_count_id, product_id, batch_id)
indexes: (organization_id, occurred_at-style list index on counted_at DESC, id DESC), (location_id, status), every FK
```
Numbering `CNT-` through `SequenceService` like every other document. No FK across modules (plain uuids).

## 8. Deliberately NOT in this plan (each is an additive next step on this seam)

Freeze/lock of a shelf during a count; two-round recount with a tolerance threshold and a second approver; scheduled cycle-count plans by ABC class; scanning and
offline entry (the endpoint takes a list, so a scanner app can post lines); count of serial numbers; counting at the in-transit location (refused); a count that
spans several locations (a count is one location by design — a warehouse with zones counts each zone-location, which plan 25 already models).

## 9. Failure modes

| Risk | Closed by |
|---|---|
| Sales during the count distort the variance | expected is replayed **as of counted-at** from the immutable ledger, not read from the live balance — tested with a sale before and after counted-at |
| Uncounted item silently written off | `counted_quantity` nullable; uncounted lines are skipped, explicit 0 is required to write a product off; tested |
| Double post (retry, double click) | state machine + `Idempotency-Key`; a replay returns the first response, a second post of a POSTED count is `COUNT_NOT_DRAFT` |
| Count posted into a closed period / far-future date | existing period lock and plan-27 rule on the write path; nothing written (tested) |
| Gain of an item with no cost | `COUNT_UNIT_COST_REQUIRED` before anything is written |
| Deadlock with sales/transfers | balance rows locked in `(productId, batchId)` order, like every stock command; mixed concurrency test (count post vs quick sales, ≥20 threads) |
| Large count (thousands of lines) | one entry, set-based expected-as-of query (one `GROUP BY` for all lines, not one per line), bounded request size (documented limit) |
| Books and stock drift | the tenth test (Σ `total_cost` = Inventory account) is extended to run after a posted count |

## 10. Files (by path; the pattern is the stock-transfer document)

New: `inventory/internal/domain/StockCount.java`, `StockCountLine.java`; `internal/persistence/StockCountRepository.java` (+ the as-of replay query as a native query next to the
balance queries); `internal/service/StockCountService.java` (+ `service/command/*`); `internal/web/StockCountController.java` + `web/request/*`; `api/view/StockCountView.java`,
`StockCountLineView.java`, `api/type/StockCountStatus.java`; `V18__stock_count.sql`.
Changed: `InventoryService` (a `postCountMovements(List<...>)` method beside `postTransitLossEntry` — writes via `writeMovement`, one `StockJournal.post`), `InventoryPermission` (+`COUNT`),
`InventoryError` (+5 codes: `COUNT_NOT_FOUND`, `COUNT_NOT_DRAFT`, `COUNT_EMPTY`, `COUNT_UNIT_COST_REQUIRED`, `COUNT_LINE_DUPLICATE`), `SourceDocType` (+`STOCK_COUNT`, blocked from generic reversal),
docs (guide trap row, PROGRESS, B-006, error and permission catalogs).

## 11. Tests (and the ten)

- `StockCountRulesTest` (no DB): state machine, nullable counted vs explicit zero, duplicate lines, tracked-product-needs-batch, posted is immutable.
- `StockCountApiIT` (raw-SQL-seeded books and stock): prefill; blind vs visible expected; counted-as-of with a sale **before** and **after** counted-at; gain/loss/zero variance; gain
  with zero average cost needs `unitCost`; per-line loss reason; **one** journal entry for many lines with right accounts, amounts, location and org-unit tags; closed period and far-future
  refused with nothing written (**test 8**, plan 27); replayed post key creates nothing (**test 5**); out-of-scope count is a 404 (**test 6**); a posted count cannot be edited.
- Extend `InventoryLedgerReconciliationIT` (**test 2**) and the stock-value-equals-GL assertion (**tenth**) to include a posted count.
- `StockCountConcurrencyIT` (**test 4** family): a count post racing quick sales and transfers on the same stock — no deadlock, no negative stock, books balanced.
- Mutation checks (each must turn a test red): compute expected from the live balance instead of as-of; treat uncounted as zero; post one entry per line; skip the `ADJUST` check on post.

## 12. How the owner verifies by hand

1. Rebuild the dev DB, `make demo`.
2. `POST /stock-counts` for Gulshan Shop with prefill → a sheet of every stocked product, all uncounted.
3. Fill in counted quantities for three products (one short, one over, one exact); `GET` shows expected / counted / variance and its value.
4. Make a sale of one of them *after* the counted-at time, then `POST /stock-counts/{id}/post` → the variance is unaffected by that sale.
5. `GET /journal-entries` shows **one** `STOCK_COUNT` entry (loss and gain lines, tagged with the shop); `SELECT sum(total_cost)` of the stock ledger still equals the Inventory account.

## 13. Verification gates

`./mvnw clean verify -Ddocs.write=true` green; one sonnet `module-auditor` scoped to the count service, the as-of query and the posting method; a commit proposal, not a commit.

## 14. Decisions for the owner (each has a default — "go" accepts all)

1. **Variance computed from the ledger as of counted-at**, no shelf freeze. *Default: yes.*
2. **Uncounted lines are skipped; only an explicit 0 writes a product off.** *Default: yes.*
3. **Posting needs `INVENTORY.ADJUST`; a new `INVENTORY.COUNT` covers counting; the book quantity is hidden from callers without `ADJUST` (blind count).** *Default: yes.*
4. **One count = one location**; zones are sub-locations. *Default: yes.*
