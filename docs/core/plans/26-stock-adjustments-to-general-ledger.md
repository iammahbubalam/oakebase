# Plan 26 — stock movements that inventory owns reach the general ledger

Status: **approved by the owner 2026-10-16 ("follow the plan", defaults accepted: `inventory → accounting`, refuse on a missing role, transit loss charged to the receiving location) and built 2026-10-16 — see PROGRESS for the build notes.**
Origin: plan 24 §4.1, priority P0. Revision 2, after a principal-architect pass over the real code (not just plan 24's description).
Plan 25 (locations, org units) is built, audited and committed; this is the next backend slice because it is the only known
correctness bug in the books.

**Goal:** every valued stock adjustment and in-transit write-off posts one balanced journal entry in the same transaction, tagged with
its location and org unit, and a new test proves stock value equals the GL inventory balance.

**In scope:** the posting hook, policy, `StockJournal`, `LedgerQuery.requireAccountFor`, the new source types, tests, docs.
**Out of scope:** see §7. **Schema:** none — no migration, no new table (the accounts and roles already exist in the standard chart).
**API surface:** no new endpoint; new error `ACCOUNTING.ACCOUNT_ROLE_NOT_MAPPED` (409); new behaviour: an adjustment into a closed or missing fiscal period is now refused.

## 1. Problem, measured

`POST /inventory/adjustments` and the in-transit write-off change stock *and its value* but post **no journal entry**.
Demo company: stock ledger 1,853,114 vs GL "Inventory" 32,504; the 1.82 M gap is exactly the opening-balance adjustments
(1,821,330) minus a transit loss (720). The standard chart already has `OPENING_BALANCE_EQUITY` (3900), `INVENTORY_GAIN` (4200),
`INVENTORY_LOSS` (5200) with account roles — **nothing posts to them**. Every real company starts with an opening-stock
adjustment, so the balance sheet would be wrong from day one.

## 2. The architectural rule this plan writes down (the thing that keeps it clean)

> **The module that owns a business document posts that document's journal entry. A stock movement that has no owning
> document module is owned by `inventory`, and `inventory` posts it.**

Today it holds without being stated: `purchasing` posts GRN / direct purchase (Dr Inventory), `sales` posts delivery (Dr COGS /
Cr Inventory); their stock movements are `RECEIPT` / `ISSUE`. Only `ADJUSTMENT_IN`, `ADJUSTMENT_OUT` (incl. the `TRANSIT_LOSS`
reason) are born inside `inventory` with nobody else to post them. `TRANSFER_*` moves value between two locations of the *same*
organization-wide GL account: no entry (documented limit: GL inventory is not split by org unit — inventory by unit comes from
the stock ledger, plan 25).

Consequence: **one choke point.** Every `ADJUSTMENT_*` movement already passes `InventoryService.applyMovement`
(adjust, transit loss, and anything future like a stock count). The posting hangs off that single place, so a new caller can
never forget it.

Considered and rejected: (a) *event-driven posting by accounting* — rule 2 forbids events enforcing ledger invariants;
(b) *accounting depending on inventory* (inverted hook) — would make the ledger know stock vocabulary, while every operational
module already depends on accounting; (c) *callers (controllers) posting* — breaks one command = one service method.

## 3. Design — three layers, each with one job

| Layer | Class (new unless noted) | Responsibility | Knows about |
|---|---|---|---|
| Policy (pure domain, no Spring) | `inventory/internal/domain/StockPostingPolicy` | maps *(movement type, reason)* → *(debit role, credit role, direction)*. A `switch` over `AdjustmentReason` with **no default** → adding a reason without deciding its accounting is a compile error | account **roles** only, never ids |
| Orchestration | `inventory/internal/service/StockJournal` | takes the *saved* movement(s), asks the policy, resolves accounts, builds one `JournalCommand`, calls `PostingService` | policy, `LedgerQuery`, `PostingService` |
| Account resolution | `accounting` `LedgerQuery.requireAccountFor(orgId, role)` (**new published method**) | one named failure `ACCOUNTING.ACCOUNT_ROLE_NOT_MAPPED` (409) naming the role | accounting only |
| Hook (existing) | `InventoryService.applyMovement` | after the movement is written: `if (type is ADJUSTMENT_*) stockJournal.post(...)` — 3 lines, no accounting logic | — |

Why this is reusable, concretely:
- **`StockJournal.post` takes a list of movements and writes ONE entry** with lines aggregated per account pair. A single
  adjustment passes a list of one; a future stock-count document, bulk opening-stock import or production run passes many — no new
  posting code, and no thousands of serialized journal entries (each entry takes the fiscal-period lock and the gapless entry-number
  sequence).
- **The policy is data-shaped, not branchy.** Future cases add rows, not code paths: returns, stock count (gain/loss), revaluation
  (a new `AdjustmentReason` + one policy row), production consumption/output (new movement types + rows).
- **No fourth copy of "required account" logic.** `SalesRequiredAccounts` and `purchasing.RequiredAccounts` are verified near-duplicates
  (the class comments say "mirrors … exactly"). Rather than copy a third, the single check moves into `LedgerQuery.requireAccountFor`.
  Migrating the two existing copies is a **separate follow-up** (their error codes `SALES.REQUIRED_ACCOUNT_NOT_CONFIGURED` /
  `PURCHASING.…` are part of the web contract, so it is not a silent refactor).

The accounting table (the policy's content):

| Movement / reason | Debit | Credit |
|---|---|---|
| `ADJUSTMENT_IN`, `OPENING_BALANCE` | `INVENTORY` | `OPENING_BALANCE_EQUITY` |
| `ADJUSTMENT_IN`, `RECOUNT` / `CUSTOMER_RETURN` / `OTHER` | `INVENTORY` | `INVENTORY_GAIN` |
| `ADJUSTMENT_OUT`, `WASTAGE` / `DAMAGE` / `PROCESS_LOSS` / `EXPIRY` / `THEFT` / `RECOUNT` / `OTHER` | `INVENTORY_LOSS` | `INVENTORY` |
| `ADJUSTMENT_OUT`, `TRANSIT_LOSS` | `INVENTORY_LOSS` | `INVENTORY` |

## 4. Value correctness (the part most plans get wrong)

- The journal amount is the **database-computed** `stock_movement.total_cost` (`GENERATED … round(quantity × unit_cost, 4)`) of the
  saved movement, read back after flush — never recomputed in Java, so ledger and GL cannot differ by rounding.
- `stock_balance` holds quantity and an average unit cost, **not** a value, so "stock value == GL" must not be defined as
  Σ(balance qty × avg cost) (rounding of the 4-dp average would make it flap). The invariant is defined on the immutable ledger:
  **`Σ stock_movement.total_cost` (signed, all movement types of the organization) `== GL balance of the INVENTORY account`**.
  That one assertion also catches any *other* leak (GRN reversal, delivery reversal, transfers), which is why it becomes the
  tenth must-have test.
- Zero-value movement (stock opened at cost 0, tiny quantity): no entry — an all-zero entry is refused by accounting — but
  `PostingService.requireOpenPeriod` is still called (the `DeliveryService.postCogsJournalEntry` pattern), so test 8 (closed period) holds.

## 5. Failure modes and how each is closed (architect audit)

| Risk | Closed by |
|---|---|
| Adjustment saved, journal fails (or reverse) | same transaction (rule 2/6); `PostingServiceImpl` is `@Transactional` REQUIRED and joins it; the movement is written first and a refused posting rolls the whole transaction back; a test forces a missing role and asserts **no** movement and **no** balance change |
| Retry double-posts | adjustment endpoint already goes through `IdempotencyGuard`; entry rides in that transaction; test replays a key and counts entries = 1 |
| Deadlock from the new lock chain | order today in sales/purchasing is *stock row → fiscal-period row → journal entry-number sequence*; adjust now follows the same order (stock lock is taken in `applyMovement` before the post). Mixed concurrency test: adjustments vs quick sales on the same product/location, ≥20 threads, asserts no deadlock/`CONCURRENT_CONTENTION` and trial balance zero (`concurrency-stress` style, sonnet) |
| Back-dated adjustment into a closed or non-existent fiscal period | now refused (`ACCOUNTING.PERIOD_CLOSED` / `NO_PERIOD_FOR_DATE`) — **intended behaviour change**, listed in B-004 for the web; organizations created through the API already get a year |
| Missing role mapping in a custom chart | 409 `ACCOUNTING.ACCOUNT_ROLE_NOT_MAPPED` naming the role, before anything is written |
| Attribution of tags | entry tagged with the movement's `locationId`/`orgUnitId` stamp (plan 25 rule 19). **Transit loss**: the movement sits at the system transit location, which accounting refuses as a tag, so the loss is charged to a *chargeable location* passed in by `StockTransferService.receiveNow` (default: the **receiving** location that counted the shortage) |
| Generic reversal of an adjustment entry unwinds the books but not the stock | `STOCK_ADJUSTMENT`, `TRANSIT_LOSS` join `ENTRY_OWNING_DOCUMENT_TYPES` (`ManualJournalService`) and `SourceDocType`; correction = an opposite adjustment (as today) |
| Inventory GL vs stock by org unit drift on transfers | unchanged, documented (plan 25 limit); not made worse |
| Bulk posting throughput | list-based `StockJournal.post` = one entry per document, not per line |

## 6. Future-proofing: what each next feature does with this seam

| Future feature | Change needed |
|---|---|
| Stock-count document | new `StockCount` aggregate creates `ADJUSTMENT_*` movements (reason `RECOUNT`) and calls `StockJournal.post(list)` once — **zero** new accounting code |
| Customer / supplier returns, credit/debit notes | owned by sales/purchasing → they post their own documents; their stock movement types are new rows in the same policy only if inventory owns them |
| Production / BOM (dairy: raw milk → ghee) | new movement types `PRODUCTION_CONSUME` / `PRODUCTION_OUTPUT` + two policy rows; cost roll-up is a separate plan; the single entry can carry WIP lines |
| Revaluation / landed cost | new `AdjustmentReason`/type + policy row; compile error until decided |
| Inventory account per product category (SAP valuation class) | the *only* place that changes is `StockJournal`'s account resolution (roles → role+category). Deliberately **not** pre-built (CLAUDE.md "no abstraction before a second implementation") |
| Multi-currency | `JournalCommand` is single-currency today (project-wide deferral); the policy has no currency concept to unlearn |
| Bulk import (CSV opening stock) | passes many movements to one `StockJournal.post` call |

## 7. Deliberately NOT in this plan

Business-date sanity (far-future / back-dating limits, plan 24 P0 item 2 — own small plan); GL inventory split by org unit;
consolidating the two existing `RequiredAccounts` copies; the place-filtered document-list rewrite; stock-count document; returns.

## 8. Deviations to be approved (CLAUDE.md: raised before implementing)

1. **Module map: `inventory → accounting`** (no cycle: accounting depends on `organization` only). Update `CLAUDE.md`/`AGENTS.md` map, guide §2.1,
   spec §5, `inventory/package-info.java`, `ModuleBoundaryTest` matrix.
2. **Ownership rule** of §2 recorded as a decision-log entry and one sentence in guide §2.1.
3. **Transit-loss attribution** default = receiving location (owner may choose the sending location).

## 9. Files

New: `inventory/internal/domain/StockPostingPolicy.java`, `inventory/internal/service/StockJournal.java`,
`test/.../inventory/StockPostingPolicyTest.java`, `test/.../inventory/StockAdjustmentLedgerIT.java`.
Changed: `InventoryService.applyMovement` (+ `postTransitLoss` takes the chargeable location), `StockTransferService.receiveNow`,
`accounting/api/query/LedgerQuery` + `LedgerQueryImpl` (`requireAccountFor`), `accounting/api/type/SourceDocType`, `accounting/internal/error/AccountingError`,
`ManualJournalService` (reversal block list), `InventoryRulesTest`/`SourceDocTypeContractTest`, `ModuleBoundaryTest`, `TestIdentities.withBooks`,
docs (CLAUDE.md, AGENTS.md, guide, spec, plan 24 note, PROGRESS decision log, B-004 thread for the new behaviour).

## 10. Tests (and the nine)

- `StockPostingPolicyTest` (no DB): every `(type, reason)` valid pair maps; direction/sign; an exhaustive-switch guard.
- `StockAdjustmentLedgerIT` (raw-SQL chart/period): each row of §3's table posts the right accounts, amount (= movement `total_cost`),
  location and org-unit tags; zero value posts nothing; missing role → 409 and nothing written; closed period → rejected (**test 8**);
  forced posting failure rolls back movement + balance; replayed key → one entry (**test 5**); transit loss charged to the receiving location;
  reversal of the entry through the generic endpoint is refused.
- **Tenth must-have test** — "stock value == GL inventory": `Σ stock_movement.total_cost == accountBalance(INVENTORY)` asserted at the end of
  `PurchaseToSaleEndToEndIT` (**test 9**) and in `InventoryLedgerReconciliationIT` (**test 2**); added to the CLAUDE.md list.
- Concurrency (**test 4** family): adjustments vs quick sales on the same stock, no deadlock, trial balance zero (**test 3**).
- Blast radius: existing ITs that adjust stock in raw-SQL organizations without a chart/period are now refused; one helper
  `TestIdentities.withBooks(org)` (roles-mapped chart + open period) is added where they fail — mechanical.
- Mutation checks (each must turn a test red): drop the hook; swap gain/loss; skip `requireOpenPeriod` on zero value; recompute amount in Java with a different scale.

## 11. How the owner verifies by hand

1. Rebuild dev DB, `make demo`.
2. `SELECT sum(total_cost) FROM inventory.stock_movement WHERE …org…` equals the GL Inventory balance (`GET /ledger/accounts/{id}/balance`) — was 1,853,114 vs 32,504.
3. `POST /inventory/adjustments` reason `WASTAGE` → a `STOCK_ADJUSTMENT` entry in `GET /journal-entries`: Dr Inventory Loss / Cr Inventory, lines tagged with location + org unit.
4. Close the fiscal period, repeat → `ACCOUNTING.PERIOD_CLOSED`.
5. Receive a transfer short → a `TRANSIT_LOSS` entry charged to the receiving location.

## 12. Verification gates

`./mvnw clean verify -Ddocs.write=true` green (error catalog regenerates); then per CLAUDE.md, **sonnet** `module-auditor` scoped to
`inventory` + the posting call, and `definition-of-done-auditor` before "done"; one commit for the slice, proposed not made.

## 13. Open questions (each has a default — "go" accepts all)

1. Approve `inventory → accounting` and the ownership rule? *Default: yes.*
2. Missing role mapping: refuse (409) rather than skip? *Default: refuse.*
3. Transit loss charged to the receiving (default) or the sending location?
