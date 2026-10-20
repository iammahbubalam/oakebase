# 04 - Universal engines: one configurable machine per concern

Status: **PROPOSED 2026-10-21 - an architecture decision for the owner's approval; no code is written.** It re-cuts plans 40-43 - and, since the second audit of 2026-10-21, **every module** - so that each recurring concern (documents, posting, open items, rules, approvals, recurrence, checks, layouts, catalogs, pricing, units, stock rules, events and notifications, data exchange, files, document output) is **one engine, configured by data**, instead of a dozen hand-written variants. The module-by-module audit behind E10-E16 is `docs/core/research/erp-corner-cases-operations.md`. Read with guide `03-implementation-guide.md` (structure, traps) and spec `02-architecture-specification.md` (authoritative).

Origin - the owner, 2026-10-21: *"A programmer builds separate small engines for each corner case or feature; a true software engineer builds one universal machine - for finance, accounting, analytics - that is highly configurable and fits every scenario. Deep-audit the plans and make it a universal, highly configurable, clean, Google-grade system."*

---

## 1. Audit: the same machine, built again and again

### 1.1 In the code that runs today (measured at `8b73d00`)

| Repetition | Count | Evidence |
|---|---|---|
| Document services each re-implementing idempotency + numbering + authorization + audit + metrics + posting | **38** services call `idempotency.execute` | grep |
| Journal lines built by hand, line by line, in the posting module's caller | **17** `new JournalLineCommand(...)` sites in sales, purchasing, inventory | grep |
| "Which account for this role?" lookups, each with its own error handling | **10** call sites; two copies of a `RequiredAccounts` helper (sales, purchasing) | grep |
| A private posting-rule engine | inventory's `StockPostingPolicy.Recipe(debit role, credit role, source type)` | code |
| Per-module copies of the same helpers | `SalesValidation` / `PurchasingValidation`, `SalesMetrics` / `PurchasingMetrics`, `SalesLabels` / `PurchasingLabels`, `SalesListPlaces` | file list |
| Recurrence | sales' delivery slots (`DAILY` / `WEEKDAY` / `MONTH_DAY` / `DATE`, every n weeks) | `V14`, `DeliverySlot` |
| Approval | a hard-coded `DRAFT -> APPROVED` on the purchase order | `PurchaseOrder.approve` |
| Generated catalogs, each with its own test and generator | errors, permissions (and plans add settings, analytics, checks) | `ErrorCatalogTest`, `PermissionCatalogTest` |

### 1.2 In my own plans 40-43 (the owner's criticism applies to them first)

| Concern | Separate variants the plans would have built |
|---|---|
| **Money documents** | expense voucher (F2), other receipt voucher (F2b), related-party receipt / payment / set-off / convert / capital call (F2c), cash transfer and till session (F7), bad-debt write-off (X4), refunds (X3), cheque events (X8), recurring journal (F3), closing entry (F8), opening entries (X9) - **about 12 document types, each with its own table, service, permissions, errors and posting code** |
| **Account choice** | roles, posting rules (X1), settlement accounts (F1), the new roles of X4-X6, inventory's recipe - **5 mechanisms** |
| **Approvals** | expense threshold (F2), sensitive purposes (F2 / F2c), convert-to-drawings (F2c), close second approver (F8), write-off (X4), price credit note (X5), supplier price variance (X6), future purchase-order chains - **8 variants** |
| **Recurrence** | recurring costs and dues (F3), recurring journals (F3), auto-reversal (X7), scheduled reports (P40 S9), alert schedules (P40 S8), plus the existing delivery slots - **6 variants** |
| **Expressions and rules** | analytics formulas (P40), statement-layout formulas (F4b), posting-rule matching (X1), dimension rules (X2), approval conditions, alert conditions, close-check severities - **7 mini-languages / matchers** |
| **Checks** | close checks (F8), data-quality KPIs (P40 DQ), reconciliation tests, alerts - **3 overlapping mechanisms** |
| **Layouts** | statement layouts (F4b), report presentation and dashboards (P40) - **2 row / column engines** |
| **Party-specific ledgers** | customers, suppliers, related parties (F2c), cheque parties (X8) - **separate columns, statements and allocation paths per party kind** |

The plans were correct feature by feature and wrong as a system: every new corner case would have added another variant. That is the trap the owner named.

---

## 2. What "universal" must mean here - and what it must not

Google-grade is not "the most generic code". It is **a small number of well-tested engines with strong invariants, typed boundaries and configuration as data**, so that the next feature is a configuration plus, at most, a thin adapter.

**The rules this design follows.**

1. **Invariants in code, choices in data.** Debits equal credits, append-only ledgers, permission AND scope, control accounts only through their sub-ledger, a closed period refuses postings - these are enforced by the engines and can never be configured away. *Which* account, *which* number series, *which* approver, *which* rows on a statement - those are data.
2. **No user-written code.** No scripting, no SQL, no Turing-complete rules. One small, safe expression language (section 3.4) - total, side-effect free, bounded, statically checked. This is the defence against the *inner-platform effect* (rebuilding a worse programming language inside the product), the classic failure of "fully configurable" systems.
3. **Typed at the edges, generic in the middle.** Modules keep typed commands and events (`SalesInvoicePosted`, not a map of strings). The engines are generic. A reader can still find "what happens when an invoice is posted" by following types.
4. **Every configuration is versioned, validated on save, audited, and stamped on what it produced.** A journal entry records the posting template and rule versions that built it (rule 19: you cannot learn later which rule posted a line).
5. **One engine per concern, many configurations - and no engine before its second user** (CLAUDE.md: "no abstraction before a second implementation exists"). Every engine below already has at least two users today or in the approved direction (section 1).
6. **Defaults equal today's behaviour**, so adopting an engine changes no number until someone configures it.
7. **Strangler migration with golden tests** (section 6): existing flows move onto an engine only when a test proves the engine produces byte-for-byte the same journal.

---

## 3. The engines (E1-E9: finance, accounting and analytics core; E10-E16: operations and platform)

```
                   +------------------------------------------------------------------+
   config (data)   |  settings & features (P42) | catalogs | rules | templates | layouts |
                   +------------------------------------------------------------------+
                         |            |            |            |            |
  +----------------+  +-------------+  +-----------+  +-----------+  +-----------+
  | E1 Document    |->| E2 Posting  |->| ledger    |  | E3 Open   |  | E8 Query  |
  |   kernel       |  |   engine    |  | (append-  |->|   items & |  |  & layout |
  | (types, life-  |  | (event ->   |  |  only)    |  | settlement|  |  (books + |
  |  cycle, number,|  |  template ->|  +-----------+  +-----------+  |  analytics)|
  |  idempotency,  |  |  accounts ->|                                +-----------+
  |  audit)        |  |  dimensions)|      E5 Approval gate   E6 Recurrence   E7 Controls
  +----------------+  +-------------+      E4 Rules & expressions (used by all)   E9 Catalogs
```

### E1 - Document kernel (`platform`)

**One lifecycle for every business document**, whatever module owns it.

- **`DocumentType` descriptor** (code-declared for system documents, data-declared for vouchers): key, owning module, number series (E1 numbering), lifecycle states and allowed transitions (`DRAFT -> [PENDING_APPROVAL] -> POSTED -> REVERSED`, with optional steps switched by settings), the posting event it raises (E2), the approval policy key (E5), the permissions per action, reversal policy, the dimensions it carries, the fields shown on its screen.
- **`DocumentPipeline`** - the 38 hand-written variants collapse into one sequence: *validate -> authorize (permission AND scope) -> idempotency -> number -> approval gate -> post -> audit -> metrics*. A module supplies the typed validation and the typed posting event; the kernel does the rest, in one transaction (rule 6).
- **Numbering** (absorbs plan 43 X10): per type, scope (organization / location), reset (never / fiscal year / calendar year), pattern - all settings, gapless, change effective next fiscal year.
- **Inspiration:** SAP document types, Tally voucher types, Odoo journals.
- **What becomes configuration:** a new voucher type ("Fuel voucher": expense accounts under 6310 only, vehicle dimension required, approval above 5 000, number series `FUEL-`) is **data entered by the owner**, not a release.

### E2 - Posting engine (`accounting`) - the accounting brain

**Every journal entry in the system is produced by one engine from a business event.** Inspired directly by Oracle's *Subledger Accounting* (event classes, journal line rules, account derivation rules) and SAP's account determination.

- A module raises a typed **posting event** (`SalesInvoicePosted`, `DeliveryPosted`, `ReceiptPosted`, `GoodsReceived`, `StockAdjusted`, `VoucherPosted` ...) carrying amounts and a **context** (organization, location, org unit, party, product category, payment method, reason, tax code, currency, due dates, dimensions).
- A **posting template** per event type turns it into lines: each template line names a *role* (`REVENUE`, `AR_CONTROL`, `COGS` ...), a side, an amount expression (E4) and which context fields become the line's party / dimensions. System templates are **code-defined, versioned and read-only** - an owner cannot make an invoice credit the bank. Voucher templates (E1 data-declared types) are constrained: each side may only use account classes the type allows.
- **Account determination** (absorbs plan 43 X1 and plan 41 F1): `(role, context)` -> account through decision tables with most-specific-match (E4); the role account is the default rule.
- **Dimension defaults and validation** (absorbs plan 43 X2's enforcement): defaults from location / party, rules per account (required / forbidden), validated before insert.
- **Stamps** on every entry: template key + version; on every line: the determination rule id (traceability, rule 19).
- Then the existing guarantees: period lock, back-date window, balance check, append-only insert.
- **What disappears:** 17 hand-built line sites, 10 role lookups, two `RequiredAccounts` helpers, inventory's `Recipe`, the separate posting code of every planned voucher. **What becomes configuration:** revenue by category, a till per shop, a wallet per provider, discount and fee accounts, a new role's account.
- **Transparency:** `GET /posting/preview` - "show me the journal this document *would* post, and which template and rule produced each line" - before saving. An accountant's favourite feature in every big ERP.

### E3 - Open-item and settlement engine (`accounting`)

**One matching engine for every party and every control account.**

- A **universal party reference** on ledger lines: `party_type` (`CUSTOMER`, `SUPPLIER`, `RELATED_PARTY`, and later `EMPLOYEE`, `BANK`, `LENDER`, `TAX_AUTHORITY`) + `party_id`, replacing the growing list of typed columns (`customer_id`, `supplier_id`, `related_party_id` ...). Labels come through an inverted `PartyDirectory` contract (like `ScopeHierarchy`), so accounting never imports the party's module.
- **Open item** = any line on a control account with a party (and a due date). **Settlement** = a match between debit and credit items of one party:
  - *same control account* - pure matching, no posting (an invoice paid by a receipt, an advance applied, a credit note applied, a refund);
  - *across control accounts of the same party* - matching plus an automatic transfer posting through E2 (a founder's loan set off against his advance; later a customer-supplier contra).
- Explicit only (the owner's plan-13 rule): the screen may suggest, nothing is applied by itself. Unapply is a compensating row. Instalments are several items with their own due dates.
- **What disappears:** separate allocation code for customers, suppliers, related parties, cheques; separate statements and agings per party kind. **One** statement, **one** aging, **one** allocation screen, parameterised by party type.

### E4 - Rules and expressions (`shared` - pure, no dependencies)

**One safe expression language and one decision-table matcher**, used by every engine.

- **Expressions:** arithmetic, comparison, `if`, `coalesce`, `min`, `max`, `round`, `safe_div`, references to named values (`@amount`, `@line.tax_base`, `@sales.net_revenue`); `BigDecimal` only; no loops, no I/O, no user functions; type-checked when saved; bounded evaluation cost.
- **Decision tables:** rows of conditions on context fields (exact value, set, range, wildcard) -> an outcome; **most specific match wins; equal-specificity overlaps are refused when the table is saved** (no ambiguity at run time); every match is explainable ("row 7 matched: category = Milk, location = any").
- **Users:** posting templates' amount lines and account determination (E2), dimension rules (E2), approval policies (E5), alert conditions and derived metrics (E8 / analytics), statement-layout rows (E8), close-check severities (E7), setting cross-validation (P42).
- **What disappears:** seven mini-languages and matchers in the plans.

### E5 - Approval gate (`platform`)

**One approval step, available to any document type.** Not a workflow engine (CLAUDE.md) - an optional state in the document's own lifecycle.

- **Approval policy** (data): document type, condition (E4 expression: `@amount >= 50000 or @purpose in ('CAPITAL', 'DRAWINGS')`), approver permission at a scope (the document's place or its org unit or the organization), number of approvals (1 or 2), maker-checker (the approver is never the preparer), optional expiry.
- The kernel (E1) puts a document into `PENDING_APPROVAL` when a policy matches; approve / reject are audited actions; a rejected document returns to draft with the reason.
- **What becomes configuration:** expense limits, sensitive vouchers, close sign-off, write-offs, credit-note price changes, price-variance overrides, **and the purchase-order approval chain the owner wants later** - all policies, no code.

### E6 - Recurrence and due-item engine (`platform`)

**One way to say "this repeats", and one queue of what is due.**

- **Schedule** (data): daily, weekly on weekdays, monthly on a day or the last day, yearly, every n periods, explicit dates, start / end, business-day adjustment (Friday -> Saturday), time zone of the organization. Expresses all of today's delivery slots.
- **Occurrence generation**, idempotent (unique `(schedule, due date)`), concurrency-safe, by one scheduled job.
- **Handlers** are an inverted contract: a module registers what an occurrence *does* - create a draft order (sales), a due recurring cost (accounting), a recurring or auto-reversing journal (accounting), a report run (analytics), an alert evaluation (analytics), a capital-call reminder (accounting).
- **What disappears:** six recurrence implementations; sales' slots migrate onto it later under a golden test.

### E7 - Controls engine (`platform/api/control` contract)

**One "check" concept for close checklists, data quality and alerts.**

- **Control** = key, label, help, scope, levels where it applies (month / quarter / year close, continuous), and `run(context) -> PASS | WARN | FAIL` with a count, an amount, details and a drill reference. Contributed by each module (inverted contract, like `MetricPack`).
- **Consumers:** the close process (blocker / warning by policy - plan 41 F8), the data-quality panel (plan 40 DQ), alert rules (plan 40 S8), and a **continuous controls** job that runs them nightly and records results (so a broken reconciliation shows up the day it happens, not at month end).
- **What disappears:** close checks, DQ metrics and reconciliation probes as three separate things.

### E8 - Query and layout engine (`analytics` for queries; the layout evaluator in `shared`)

- **Queries:** plan 40's semantic layer is already one engine (metric packs, dimensions, periods, comparisons, analyzers). It stays.
- **Layouts** (absorbs plan 41 F4b and the presentation half of plan 40): one **row / column layout evaluator** (pure, in `shared`): rows = selectors or formulas (E4), columns = periods / comparisons / places / scenarios, totals, subtotals, *unmapped* row, formatting. **Two data feeds, one engine:** `accounting` evaluates statement layouts against account balances (the certified books - accounting cannot depend on analytics, so the evaluator lives below both); `analytics` evaluates report layouts against metrics. A profit-and-loss in the books and a management P&L in analytics are the same layout technology.
- **What disappears:** two row / column engines and two formula grammars.

### E9 - Catalogs and contributions (`platform` + test support)

**One mechanism for everything a module contributes**: permissions, error codes, settings and features (P42), document types (E1), posting events and templates (E2), party types (E3), controls (E7), metric packs and dimensions (P40), recurrence handlers (E6).

- A module declares descriptors; the platform collects them at start-up (the `ScopeHierarchy` pattern, already proven); **one generic catalog test** checks uniqueness, completeness (label, help, permission), cross-references, and regenerates `docs/core/api/*-catalog.md`.
- Every engine's configuration screen and every generated document comes from the same registry - so a new contribution is visible to admins and documented the day it ships.
- **What disappears:** one test and one generator per catalog.

### E10 - Pricing and discounts (`catalog` owns the definitions; sales and purchasing call it)

**One price-finding procedure for selling and buying**, modelled on SAP's *condition technique* and Odoo's pricelist rules, kept deliberately smaller.

- **Price lists** (data): a list has a direction (`SALE` / `PURCHASE`), a currency (base for now), a validity range, and **rules**, each a row of a decision table (E4): conditions on product / category (tree) / pack unit / customer or supplier / customer group (the unused *price category* finally used) / place / quantity range / date range -> an outcome: a fixed price, a percentage or amount off another list, or a **formula** (E4: `@base * (1 + (@fat_pct - 3.5) * 0.08)` for milk bought by fat content).
- **Procedure** (data, ordered steps): base price -> customer / group adjustments -> quantity breaks -> promotions -> limits (minimum price, maximum discount per role; breach -> E5 approval). Each step's result is kept on the document line (*price trace*: which list and rule produced the price) - the same traceability as posting.
- **Promotions:** buy X get Y (free lines, plan 43 X6), bundle prices, validity, place, customer group.
- **Users:** sales order and counter sale (suggested price; overriding needs permission), purchasing (supplier price lists, quality-based raw-milk prices from readings recorded on the goods receipt), analytics (price realisation vs list).
- **Absorbs:** `SalesPriceBook`'s two lookups, `customer_price`, `price_list`, plan 40 R1-3 (price history - validity ranges *are* history), study items O-1, O-2.

### E11 - Units and measures (`catalog`)

- **Global conversions** (kg = 1000 g, L = 1000 ml) + **per-product conversions** (today's table) + **pack hierarchy** (bottle -> crate of 24 -> pallet of 40 crates), each pack with its own barcode.
- **Reporting units** per product (`1 kg ghee = 22 L milk-equivalent`, `1 L milk = 1 L milk-equivalent`) so analytics can add different products in one comparable measure without ever mixing raw units.
- Today's `UomConverter` becomes the engine's API; precision rules (6 decimals, rounding at the document line) in one place.

### E12 - Stock rules (`inventory`)

The stock *ledger* is already one engine (movements, balances, reservations). What repeats is the **rules around it**:
- **Allocation strategy** per product or place (setting): `FEFO` (today, inside reservations), `FIFO` by receipt, or `MANUAL` (the user picks the batch); used by reservations, deliveries, transfers and returns alike.
- **Replenishment rules** per product × place: min / max or reorder point + order quantity + lead time from the supplier; a nightly suggestion list (E6) and a stock-out alert (E7 / E13). Absorbs the unused `reorder_point`.
- **Count schedules** (E6) and **quality states** (places that cannot sell, blocked batches - already there).
- Bins and serial numbers remain deferred; the engine's strategy interface is where they would plug in.

### E13 - Events and notifications (`platform`) - the outbox, built at last

- **Event backbone:** documents (E1) write domain events to `platform.outbox` in their own transaction (the spec section 11.2 design, never built); one poller drains it with `FOR UPDATE SKIP LOCKED`; handlers are idempotent (rule 14). Analytics rollups, alerts, integrations and notifications all subscribe here - nothing calls them synchronously.
- **Notifications:** *rule* (event type + E4 condition -> recipients by permission at scope, or a named party) -> *template* (per language, Bangla and English, with fields) -> *channels*: in-app inbox first, then SMS (a Bangladeshi gateway adapter) and email; per-user preferences and quiet hours; delivery log with retries.
- **Users:** approvals waiting (E5), alerts (plan 40), stock low (E12), payment overdue (E3), order / delivery messages to customers, statements by email, task reminders (E6).

### E14 - Data exchange (`platform`)

- **One import / export framework** for every entity a module registers (E9 contribution): column mapping, templates, **validate-then-apply** (today's go-live script semantics: check reports every error by file and line, apply is idempotent), dry-run diff, progress, audit.
- Export of any list or report (CSV / XLSX) through the same engine and the same permission and scope checks.
- **Users:** go-live and opening balances (plan 43 X9), price list updates (E10), stock counts, customer and product updates, bank statements later; integrations (webhooks out, API keys in) later build on it.

### E15 - Files (`platform`)

- A **file store** behind one interface (local volume on the server first, S3-compatible later), content-addressed, size and type limits, virus scan hook, retention policy.
- **Attachments** link a file to any document or master record; **access follows the document's own permission and scope** (rule 12, rule 16) - a file is never public.
- **Users:** receipt photos on expense vouchers, scanned supplier bills, proof of delivery, cheque images, contracts, product pictures.

### E16 - Document output (`platform` engine, templates per module)

- **Templates** (data, versioned) per document type and format: A4 invoice, delivery challan, receipt, 80 mm thermal slip, statement, Mushak forms later; company logo, BIN, address, Bangla or English, amounts in words (lakh / crore).
- Rendering to HTML (printed by the browser) and to PDF on the server for e-mail (E13) and archiving (E15 - a copy of what was sent is kept).
- **Users:** every document of sales, purchasing, accounting and inventory; close packs and statements.

### Shared components (libraries, not engines)

- **Contact component** (`shared` value types + a small library): address, phone (Bangladeshi formats), contact person, geo point. Customer, supplier and organization keep their own tables (module ownership), but validation, normalisation and the child-record rules (archived parent is read-only, bounded lists) are written once. Closes the duplicated backlog items of both modules.
- **E3 extended to quantity balances:** an open item may be in a unit instead of money, so *returnable containers* (crates, cans) form a per-customer balance: a delivery issues 10 crates to the shop's container account, a return takes 8 back, 2 remain owed; an optional deposit posts money through E2.

### Shared data models, decided once

| Model | Decision |
|---|---|
| **Party** | `party_type` + `party_id` on ledger lines and open items (E3); master data stays in its module; `PartyDirectory` contract for labels |
| **Dimensions** | built-in (place, org unit, party, product category via context) + up to 8 configurable financial dimensions with values and rules (plan 43 X2), stored validated in `journal_line.dimensions` and read by analytics as ordinary dimensions |
| **Money and quantity** | `Money` / `Quantity` value types (`shared`), base currency today, transaction-currency columns reserved (plan 43 X0) |
| **Time** | business date `occurred_at`, organization time zone, fiscal calendar; one resolver for every date picker (plans 40, 41) |
| **Configuration** | settings and features (P42), versioned, audited, scoped location -> org unit -> organization -> default |

---

## 4. How every planned feature becomes configuration

| Planned feature (plan) | Becomes |
|---|---|
| Expense voucher (41 F2) | voucher type `EXPENSE` (E1) + template (E2) + approval policy (E5) |
| Other receipt voucher (41 F2b) | voucher type `RECEIPT` |
| Related-party receipts, payments, split purposes (41 F2c) | voucher types with party type `RELATED_PARTY`; purpose = template variant |
| Set-off, convert to drawings (41 F2c) | cross-account settlement (E3) |
| Capital calls (41 F2c) | expected open items (memo) + recurrence reminder (E6) |
| Cash transfer / contra (41 F7) | voucher type `CONTRA` |
| Till session (41 F7) | a document type whose close raises a variance posting event |
| Recurring costs, recurring and auto-reversing journals (41 F3, 43 X7) | schedules (E6) + handlers creating vouchers / journals |
| Close checklist (41 F8) | controls (E7) + approval policy for sign-off (E5) + layout packs (E8) |
| Statement layouts (41 F4b) | layouts (E8) |
| Settlement accounts (41 F1), account determination (43 X1) | decision tables (E2 / E4) |
| Open items, advances, refunds, instalments (43 X3) | E3 |
| Payment fees, discounts, withholding, write-off (43 X4) | template lines on receipt / payment events + roles (E2) |
| Returns, credit / debit notes (43 X5) | sales / purchasing documents on E1, posting events on E2, settlement on E3 |
| Charge / service lines, discounts, rounding, price variance (43 X6) | document line kinds + template lines (E2) |
| Cheque register (43 X8) | document type `CHEQUE` with lifecycle on E1, events on E2, unapply on E3 |
| Opening balances (43 X9) | voucher type `OPENING` + importer |
| Numbering (43 X10) | E1 numbering |
| Analytics alerts, targets, scheduled reports (40 S8-S9) | E4 conditions, E6 schedules, E7 checks |
| Customer price, list price, price categories, quantity breaks, promotions, farmer quality prices | E10 |
| Unit conversions, pack hierarchy, reporting units | E11 |
| FEFO / FIFO picking, reorder and min / max, count schedules | E12 |
| Alerts, approval-waiting messages, customer SMS, reminders; analytics refresh | E13 |
| Go-live import, price updates, list exports | E14 |
| Receipt photos, scanned bills, proof of delivery | E15 |
| Invoices, challans, receipts, statements, thermal slips | E16 |
| Customer / supplier addresses and contacts | shared contact component |
| Returnable crates and cans | E3 quantity balances |
| **Future: VAT, fixed assets, loans, payroll, budgets, PO approval chains** | mostly configuration on E1-E7 plus a thin module for their own master data (tax codes, asset register, loan schedule, employees) |

---

## 5. Placement and dependencies (the boundary test stays green)

| Engine | Package | May use | Used by |
|---|---|---|---|
| E4 rules / expressions, E8 layout evaluator | `shared` | nothing | everyone |
| E1 document kernel, E5 approvals, E6 recurrence, E7 control contract, E9 catalogs, party contract | `platform` (`api` + `internal`) | `shared` | every module |
| E2 posting engine, E3 open items | `accounting` | `platform`, `shared`, `organization` | inventory, purchasing, sales (as today - no new edge) |
| E8 queries | `analytics` | `platform`, `shared`, `organization` (inverted packs) | nobody |
| E10 pricing, E11 units | `catalog` | `platform`, `shared`, `organization` | inventory, purchasing, sales (as today) |
| E12 stock rules | `inventory` | as today | purchasing, sales (as today) |
| E13 events / notifications, E14 data exchange, E15 files, E16 document output | `platform` | `shared` | every module (contributions through E9) |

No module gains a new dependency. `sales` and `purchasing` still never see each other. Contributions flow upward through inverted contracts, as `ScopeHierarchy` does today.

---

## 6. Migration: strangler, never a big bang

1. **Build each engine with its first new user** (e.g. E1 + E2 with the expense voucher), not in the abstract.
2. **Move existing flows one at a time behind a golden test:** for each existing document, a test posts it the old way and the engine way on the same fixture and asserts **identical journal entries** (accounts, amounts, sides, stamps) and identical stock movements. Only then is the old path deleted.
3. Order of migration: inventory adjustments (smallest), purchasing, sales, quick sale last (the hot, serialized path - measured against `PERFORMANCE.md` before and after).
4. Each move is one reviewable slice; the full suite and the ten tests run green at every step.
5. Production is empty today, so the switch needs no data repair; after go-live the same procedure still works because the ledger shape does not change.

---

## 7. Cost - honest

| | Before (plans 41 + 43 as written) | After (engines + configuration) |
|---|---|---|
| Building the engines (E1-E7, E9) incl. migrating the existing 38 services and 17 posting sites | - | about **40-45 days** |
| Features of plans 41 and 43 on top | about **60 days** | about **25 days** (mostly configuration, screens, tests) |
| **Total for the same scope** | **~60 days** | **~65-70 days** (about 1-2 weeks more) |
| Each future module (VAT, fixed assets, loans, payroll, budgets, approval chains) | a full feature build each | **roughly a third to a half less**, because posting, approval, recurrence, documents and checks already exist |

Plan 40 (analytics) and plan 42 (configuration) are unchanged in size; plan 40 shares E4 / E6 / E7 / E8 instead of building its own. The finance programme goes from about 22-25 weeks to about **24-27 weeks** - in exchange for a system whose next ten features are configuration.

**Operations and platform engines (E10-E16), estimated separately:** E10 pricing about 6 days, E11 units 2.5, E12 stock rules 4, E13 events and notifications 6 (outbox, in-app, SMS adapter), E14 data exchange 4, E15 files 3, E16 document output 4, shared contact component 2, E3 quantity balances 2 - about **33-35 days**, built when their first feature needs them (E13 with the first alert or approval message, E16 with the first printed invoice, E10 with price lists), not all at once.

## 8. Risks and how they are contained

| Risk | Containment |
|---|---|
| **Inner-platform effect** - the configuration becomes a bad programming language | E4 is deliberately small and total; no scripting; invariants in code; templates for system events are read-only |
| Generic code is harder to follow | typed events and commands at module edges; `posting/preview` and rule explanations; one engine per concern means one place to read |
| A configuration mistake posts wrong numbers | validation on save, preview before save, stamps of template / rule versions on every entry, controls (E7) nightly, audit of every change |
| Migration breaks the books | golden tests per flow; strangler order; full suite green at each step |
| Engine becomes a bottleneck on the hot path | decision tables cached per organization, invalidated on change; quick sale measured before / after |
| Over-engineering | every engine has two or more users today (section 1); defaults equal today's behaviour; no engine for a concern that has one user |

## 9. Decisions for the owner (defaults; "go" accepts all)

| # | Decision | Default |
|---|---|---|
| D-E1 | Adopt the nine engines as the architecture of finance, accounting and analytics (this document) | **yes** |
| D-E2 | System posting templates are code-defined and read-only; owners configure accounts, dimensions, voucher types, approvals, schedules, layouts - never the debit / credit structure of a sale | **yes** |
| D-E3 | One safe expression language (no scripting, no user code) | **yes** |
| D-E4 | Universal party reference (`party_type` + `party_id`) on ledger lines, replacing more typed party columns | **yes** |
| D-E5 | Migrate existing flows onto the engines under golden tests, quick sale last | **yes** |
| D-E6 | Accept about 1-2 extra weeks now for cheaper features afterwards | **yes** |
| D-E7 | Owners may define their own voucher types (within allowed account classes) | **yes** |
| D-E8 | Add E10-E16 and the shared contact component; build each with its first real user | **yes** |
| D-E9 | Pricing definitions live in `catalog` (one engine for sale and purchase prices); sales and purchasing call it | **yes** |
| D-E10 | Notifications: in-app first, SMS second (a Bangladeshi gateway), email third | **yes** |
| D-E11 | Files on a local volume of the server first, S3-compatible later; never public | **yes** |
| D-E12 | Returnable containers tracked as quantity balances per customer | **yes** |
