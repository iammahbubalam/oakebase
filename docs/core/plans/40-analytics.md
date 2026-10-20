# Plan 40 - Analytics: one engine that answers any business question, scoped to the person asking

Status: **PROPOSED 2026-10-20 - stop for the owner's approval; no production code, test or migration is written.** Origin: the owner cannot see anything as an owner - no revenue, profit, cost, average price, daily or monthly expense, branch or region comparison, customer view - and asked for a deep audit and a plan for an analytics module with "google-grade" breadth, a base engine others build on, and whatever the financial module needs. Companion documents:

> **Re-cut by `docs/core/architecture/04-universal-engines.md` (2026-10-21, proposed).** The features below stay; *how* they are built changes: each is a configuration of one of nine engines (document kernel, posting engine, open items, rules / expressions, approvals, recurrence, controls, query / layout, catalogs) instead of its own table, service and posting code. Section 4 of that document maps every item of this plan to its engine.

- `docs/core/research/analytics-kpi-catalogue.md` - the long list: **326 KPIs and analyzers, plus a 52-report standard library**, each with its definition, how it can be sliced, whether the data exists today (R0-R3) and a priority.
- `docs/core/plans/41-financial-foundations.md` - the accounting and expense upgrades the finance KPIs need, including month / quarter / year close and customisable statement layouts.
- `docs/core/plans/43-finance-core-flexibility.md` and `docs/core/research/erp-corner-cases.md` - the finance-core changes (returns and credit notes, discounts, account determination, open items, dimensions) found by checking about 150 corner cases against the big ERP systems; analytics reads the richer data they produce.
- `docs/core/plans/42-configuration-platform.md` - settings and feature switches: **everything this plan calls "configurable" (week start, thresholds, labels, defaults, feature on / off) is read from there**, so an owner changes it on screen and no module grows its own settings table. Built first.
- Plan 39 (a `PLATFORM` scope) matters only for the group view over several companies (section 16, D14).

---

## 1. Verdict

**The books are good; the owner's window onto them does not exist.** The ledgers are append-only, signed, time-stamped by business date (`occurred_at`) and stamped with the place they happened in (`location_id`, `org_unit_id`, rule 19). That is exactly the raw material analytics needs, and most of it is already there: **243 of the 326 catalogued KPIs (75 %) are computable from data that exists today.** What is missing is (a) the engine that composes, slices, compares and scopes the numbers, and (b) a short list of financial facts the system never captures - above all **operating expenses**, which have no document and almost no accounts, so *net* profit, daily and fixed costs cannot be known (58 KPIs, plans 41 and 43).

Today the only owner-facing reads are the trial balance, an account balance, journal entries by document, customer and supplier statements, stock balances / movements / availability, one day's delivery demand, and the document lists with `from` / `to`. To learn "revenue this month" a client would have to page through every invoice and add them up itself, and could not know profit, because cost sits on delivery lines nobody publishes.

The design in one paragraph: a new top-of-the-stack module **`analytics`** that owns a **semantic layer** - a code-declared registry of *metrics* and *dimensions*, a time and calendar resolver, a query planner, a formula evaluator for derived metrics, comparison and post-processing, and a set of reusable *analyzers* (Pareto, price-volume-mix bridge, RFM, cohorts, aging, forecast, anomaly). The data stays where it is owned: every source module implements a small **inverted contract** (`MetricPack`, in `platform/api/analytics`, the same shape as `ScopeHierarchy`) that answers "sum these measures by these dimensions over this period and these places" from its own tables with its own SQL. The engine never reads another module's tables, never needs the layer matrix rewritten, and never trusts a client with a place it may not see. New KPI = a metric definition (plus, at most, one SQL in the owning module). New data = a new pack. The engine does not change.

---

## 2. Audit

Everything below was measured on the code and schema at commit `8b73d00`, not recalled.

### 2.1 What exists, by domain

| Domain | Facts that exist (table.columns) | Dimensions stamped on them | Read paths today |
|---|---|---|---|
| **Sales** | `sales_order` / `_line` (qty, `unit_price`, `entered_*`, `scheduled_for`, `source_template_id`); `delivery` / `_line` (qty, **`unit_cost`**, `batch_id`, `reversal_of_id`); `sales_invoice` / `_line` (qty, `unit_price`, `line_total`, **`delivery_line_id`**); `customer_receipt` (amount, `payment_method`); `customer_price`; `recurring_order_template` + slots | `location_id`, `org_unit_id`, `customer_id`, `product_id`, `created_by`, `occurred_at` | document lists + `from`/`to`; `GET /sales/demand`; customer statement |
| **Ledger** | `journal_entry` (`source_doc_type`, `source_doc_id`, `reversal_of_id`, `fiscal_period_id`), `journal_line` (debit, credit, `account_id`, `customer_id`, `supplier_id`, **`location_id`**, **`org_unit_id`**, `project_id`, `dimensions jsonb`), `payment_allocation` | place, partner, account, source document | trial balance (by fiscal year), account balance, entries by document, partner statements |
| **Inventory** | `stock_movement` (signed `quantity`, `unit_cost`, generated `total_cost`, `movement_type`, `reason_code`, `batch_id`, `created_at`); `stock_balance` (on hand, reserved, `avg_unit_cost`, generated `total_value`); `batch` (`expires_on`, `manufactured_on`, status); `stock_reservation`; `stock_transfer` (+ dispatched / received times); `stock_count` (+ expected, counted, `booked_variance`) | `location_id`, `org_unit_id`, `product_id`, `batch_id` | balances, movements (by location + product + reason + dates), availability |
| **Purchasing** | `purchase_order` / `_line`; `goods_receipt` / `_line` (qty, `unit_cost`, `batch_id`); `supplier_invoice` / `_line` (price, tax, `due_date`); `supplier_payment` (`payment_method`); `direct_purchase` / `_line` | `location_id` and `org_unit_id` on receipts and direct purchases only; **none** on supplier invoices and payments | document lists |
| **Customers** | `customer` (`stage` LEAD / PROSPECT / CUSTOMER, `converted_at`, `source`, `category`, `price_category`, `assigned_to`, `credit_limit`, `payment_terms_days`), addresses with district / city **and latitude / longitude**, `customer_interaction` | - | lists, lookup, statement |
| **Suppliers / catalog** | supplier kind (farmer / company), terms, `lead_time_days`; product category, brand, pack size, shelf life, `reorder_point`, batch tracking; `price_list` (one current price) | - | lists |
| **Organization** | org-unit tree (`parent_org_unit_id`, free-text `kind`), location tree (`parent_location_id`, `operated_by_org_unit_id`, address district / city), organization `timezone`, `base_currency`, `fiscal_year_start_month` | - | `OrgUnitQuery.subtreeIds`, `LocationReachQuery` |

**Strengths to build on:** signed append-only ledgers; stamps that survive reorganisation; UUIDv7 ids (time-ordered); `stock_movement.created_at` and `journal_entry.created_at` for incremental reads; reason codes for losses; batches with expiry; a per-line cost on every delivery (so margin per product, customer and place is derivable); org-unit and location hierarchy queries; PostgreSQL 18 (window functions, `GROUPING SETS`, `date_bin`, partitioning, generated columns).

### 2.2 Constraints that shape the design (each verified)

| # | Constraint | Where it was verified | Consequence |
|---|---|---|---|
| C1 | **The layer matrix forbids reading the data sources.** `sales` and `purchasing` "may not be accessed by any layer"; `customer` only by `sales`; `supplier` only by `purchasing`; `catalog` only by `inventory`, `purchasing`, `sales`; `inventory` only by `purchasing`, `sales`; `accounting` only by those three. | `ModuleBoundaryTest.moduleDependenciesFollowTheMatrix` | An analytics module that imports each module's `api` is a build failure, and rewriting the matrix would undo the boundary that keeps documents from knowing each other. **Invert the dependency** (section 5.2). |
| C2 | `sales` and `purchasing` publish **no `api/query` at all** (only enum types). | `ls sales/api`, `purchasing/api` | Their facts are unreachable to other modules by design. They must publish a contract; the inverted one is the cheapest. |
| C3 | **There is no event pipeline.** The `platform.outbox` table exists (V1) but nothing writes to it or drains it; the only event in the code is the in-process `OrganizationCreated`. | grep of `core/src/main` | Do not design analytics as an event consumer. Ledgers are append-only, so **watermark pulls** are safe, simple and need no new infrastructure (section 5.11). |
| C4 | **Accounting permissions are organization-scope only**; the place stamps are "reporting tags, not scopes". A branch manager cannot read branch figures through `ACCOUNTING.READ`. | `AccountingPermission` javadoc | Analytics needs its own permission family evaluated *per place* with `LocationReach`, as `SALES.READ` lists already are. |
| C5 | **The ledger has no product dimension and a single revenue account** (`4100`). Revenue by product, customer or category exists only on sales lines; the ledger gives the totals to reconcile against. | `JournalLineCommand` call sites; `StandardChart` | Two sources, one engine, one reconciliation KPI (DQ-001). |
| C6 | **Reversal documents store positive quantities** (`DeliveryLine.quantity` is positive on both halves). Summing lines naively double-counts reversed deliveries. | `SalesInvoiceService` comments; `DeliveryService` | Read the *signed* ledgers (`stock_movement`, `journal_line`) wherever possible; where document lines are needed, the pack flips the sign of a reversal and excludes reversed pairs explicitly, with a test. |
| C7 | **Supplier invoices, supplier payments and manual journals carry no place.** | `SupplierInvoiceService`, `SupplierPaymentService` call sites (`null, null`) | They are *organization-level facts*: visible to a holder at organization scope, invisible to a place-scoped holder, never silently attributed to a branch. A small additive stamp for payments (R1) lets cash be seen by branch. |
| C8 | **The chart and the cash model are too thin for finance KPIs.** Three expense accounts (COGS, inventory loss, depreciation); no expense document; one `CASH` and one `BANK` account per organization (`account_role_unique`), with `MOBILE_BANKING` mapped to `BANK`; no year-end closing; no statement section or cost behaviour on accounts. | `StandardChart`, `SalesRequiredAccounts`, `FiscalCalendarService` | Plan 41. Until then profit stops at *gross* profit and the engine says so (a caveat on the metric, not a silent zero). |
| C9 | **No discounts, returns / credit notes, VAT, salesperson, sale channel, invoice due date, price history.** | grep of all migrations | 13 KPIs wait on features still deferred (R3); 12 need a small additive field (R1). Revenue is overstated by whatever customers return - recorded as a caveat on SL-001. |
| C10 | **Units are heterogeneous** (litres, kg, pieces); quantities are in the base unit. | `V14` comment, `catalog.uom` | A quantity is never summed across units; the engine returns it per unit. |
| C11 | **Writes are serialised and the tail is already long**: a quick sale tops out near 22 per second; with 8 callers p99 was about 6 seconds (`docs/core/PERFORMANCE.md`). | PERFORMANCE.md | Analytics must take **no locks**, run on its own small connection pool with a statement timeout, and queue behind a concurrency limit, so a heavy dashboard cannot slow a counter sale. |
| C12 | `journal_line` has no `organization_id` and no `created_at`; its only account index is `(account_id)`; place indexes are partial. | `V10` | Organization filtering goes through `journal_entry`; incremental reads key on `journal_entry.created_at`; ledger aggregation indexes are added with the pack that needs them (measured, not guessed). |
| C13 | **Identity has no `api/`**; super admins are invisible to non-super-admins (R6, plan 38). | `CLAUDE.md`, plan 38 | User labels ("recorded by") come through the same inverted contract, implemented in `identity`, and must obey R6. |
| C14 | **Out-of-scope returns 404 with the same code as "unknown"** (rule 16). | rule 16 | An unauthorised metric, dimension, report or place is indistinguishable from a non-existent one. |
| C15 | Production is one business, a few thousand documents a day at most; "millions of transactions" means *lifetime* volume (requirement A6). | `01-requirement-audit.md` | Live aggregation over indexed ledgers is enough to start. Pre-aggregation is **designed, built only when a measured budget fails** (section 5.11), except the daily stock snapshot, which history cannot do without. |

### 2.3 Findings (what is wrong or missing today)

| # | Sev | Finding |
|---|---|---|
| A-1 | **HIGH** | **No owner-facing analytics of any kind** (revenue, profit, averages, trends, comparisons, rankings, branch or region views, customer views, targets, alerts). |
| A-2 | **HIGH** | **Operating expenses cannot be recorded or analysed**: no voucher, three expense accounts, no cost behaviour (fixed / variable). Net profit, daily / monthly / fixed cost, break-even and cash runway are unknowable. |
| A-3 | **HIGH** | **No financial statements**: no income statement, balance sheet, cash-flow statement; no aging; the trial balance is the only statement. |
| A-4 | MED | **No receivables / payables aging** and no invoice due date, so "who is overdue" cannot be answered (`BACKLOG.md` already records the want). |
| A-5 | MED | **Cash is one pot**: one cash and one bank account, mobile-banking money mixed into bank; cash by branch is possible only through location stamps, supplier payments have none, and there is no till reconciliation. |
| A-6 | MED | **No budgets or targets** - nothing to compare an actual with. |
| A-7 | MED | **Sales facts are locked inside `sales`** (no published query), so even the existing KPIs of other modules cannot use them. |
| A-8 | LOW | **Reorder points are one company-wide number with no reader**; expiry and loss data exist but no report reads them (`BACKLOG.md`). |
| A-9 | LOW | **No calendar intelligence**: week start, weekend, fiscal periods and local festivals (Eid, Ramadan) are not modelled, yet drive this business's demand. |
| A-10 | **HIGH** | **Revenue is overstated by returns, and a return is even booked as an inventory *gain*** (a `CUSTOMER_RETURN` stock adjustment posts Dr Inventory / Cr Inventory Gain; revenue and the receivable are untouched). Fixed by plan 43 X5 (credit notes); until then every revenue KPI carries that caveat. |

---

## 3. Goals, non-goals, principles

**Goals.** (1) The owner opens one screen and sees how the business is doing *today* - revenue, profit, cash, receivables, stock at risk, what changed and why. (2) Any number can be sliced by time, place (organization, region, branch, location), product, customer, supplier, user, payment method and more, compared with a previous period or last year, and drilled to the documents behind it. (3) Every viewer sees only the places and money they are entitled to, and is told what they are *not* seeing. (4) A new KPI or a new data source is added without changing the engine. (5) Numbers reconcile to the ledgers, and the system proves it continuously.

**Non-goals (this plan).** A BI product; user-authored SQL; machine-learning models; a data warehouse; real-time streaming push; e-mail / SMS delivery; multi-currency; the financial features of plan 41 and the deferred documents (returns, discounts, VAT, production, HR); the web UI itself (specified here, built by the frontend session).

**Principles.**
1. **Derived, never authoritative.** Analytics stores nothing a ledger does not; every analytics table can be dropped and rebuilt. (Rule 1 is not touched: no balance on master data.)
2. **Definitions live in code and are versioned.** A metric has one definition, one unit, one owner, one version. A changed formula bumps the version and is visible in every result.
3. **Permission AND scope on every cell** (rule 12), evaluated by the engine, not trusted from a request.
4. **Ratios are computed after summing,** never averaged (a region's margin is its profit over its revenue).
5. **Empty is not zero.** A bucket with no data is null; an additive total in a dense time series is zero.
6. **Honest labelling.** Every result says what period, which places, what freshness and which caveats it covers.
7. **Measure before optimising.** The live tier ships first; rollups arrive when a budget is missed.
8. **No lock, no load on the write path.** Read-only snapshot transactions, a dedicated pool, a timeout, a concurrency limit.

---

## 4. Alternatives considered

| Option | Verdict |
|---|---|
| **Embed a BI tool (Metabase, Superset) on a read-only database role** | Fast to start, but it cannot express *permission AND scope per location* without row-level security, which this project forbids ("no RLS"); it duplicates definitions outside the code; and it bypasses rule 16. Rejected. A BI tool could still sit *beside* the engine later, fed from its API or from exported facts. |
| **Each module ships its own report endpoints** (today's pattern, extended) | N reports × M filters, inconsistent definitions, no composition (cannot put revenue and expense on one chart), no drill, no saved views. Rejected as the primary design; the existing statements stay. |
| **Analytics imports every module's `api`** | Fails C1; would need `sales` / `purchasing` opened to a new layer, weakening the rule that documents never see each other. Rejected. |
| **Event-sourced read models off the outbox** | The outbox is not built (C3); at-least-once handlers, replay and backfill are a project of their own; and drift between events and ledgers becomes a new class of bug. Deferred; the SPI does not preclude it. |
| **Materialized views owned by each module** | Refresh is all-or-nothing (no incremental), takes locks, and a view over module tables read by another module is still a table read (rule 4). Rejected. |
| **Analytics reads the source tables directly with SQL** | Breaks rule 4 and the boundary test. Rejected. |
| **Inverted `MetricPack` contract + live queries + optional incremental rollups** | **Chosen.** No new infrastructure, no matrix rewrite, one definition per metric, scope enforced in one place, scales by measured need. |

---

## 5. Architecture

### 5.1 Picture

```
                     owner / manager / clerk  (web)             other clients (export, scripts)
                                  |                                          |
                         /api/v1/analytics/*   ---- one API, one permission model ----
                                  |
   +------------------------------v--------------------------------------------------------+
   | analytics   (top of the stack; nothing imports it)                                    |
   |                                                                                       |
   |  registry ---> planner ---> executor ---> merge ---> derive ---> compare ---> post    |
   |  (metrics,     (split by    (live | rollup | hybrid;  (conformed   (formulas,  (periods,  (share,rank,
   |   dimensions,   pack, scope, read-only snapshot,      dimension    ratios     SPLY,      running,topN,
   |   versions)     time grain)  bulkhead pool, timeout)  keys)        after sum) like-for-like) others)
   |                                                                                       |
   |  analyzers: pareto . bridge . rfm . cohort . aging . funnel . forecast . anomaly      |
   |  saved objects: reports . dashboards . segments . targets . alerts . events calendar  |
   |  operations: freshness . rebuild . reconciliation (data-quality KPIs)                 |
   +--------------------------^----------------------^-------------------^----------------+
                              |  inverted contract: platform/api/analytics (MetricPack, DimensionSource)
        +---------------------+-----------+----------+--------+----------+-----------+-----------+
        | sales       | accounting | inventory | purchasing | customer | catalog | supplier | identity | organization
        | revenue,    | GL lines,  | movements,| spend,     | profile, | product | supplier | user     | places,
        | cost, qty,  | balances,  | positions,| payables,  | funnel,  | labels, | labels,  | labels   | hierarchy
        | orders,     | statements | expiry,   | lead times | CRM      | category| kind     | (R6-safe)| reach
        | receipts    | (plan 41)  | losses    |            |          |         |          |          |
        +-------------+------------+-----------+------------+----------+---------+----------+----------+------------
                         each pack: its own SQL on its own tables; nothing crosses a module boundary
```

### 5.2 Module placement and the dependency rule

- New module package `analytics`. In `ModuleBoundaryTest`: add it to `MODULES` and as a layer that may access `shared`, `platform` and `organization` only, and **that nothing may access** (like `sales`, `purchasing`). Add `analytics` to the lists of layers allowed to access `organization` and `platform`.
- New published contract package **`platform/api/analytics`** (precedent: `platform/api/security/ScopeHierarchy`, `platform/api/guard`). It holds types only: no module is imported.
- Each source module implements it from `<module>/internal/analytics/` - a new package kind "metric packs: read-only implementations of `platform.api.analytics` contracts", added to guide section 1's table in the same slice. Packs carry no `@Transactional` (the engine's read-only transaction wraps them, as with every other query) and are collected by Spring as `List<MetricPack>` exactly as `ScopeHierarchy` implementations are.
- **Result:** the matrix stays as it is; `sales` still knows nothing of `purchasing`; adding a pack never touches the engine.

### 5.3 The contract (sketch of `platform/api/analytics`)

```java
public interface MetricPack {
    String id();                                        // "sales", "gl", "stock", "purchasing", "customer"
    List<MetricDef> metrics();                          // static, code-declared; the registry reads it at start-up
    List<DimensionDef> dimensions();                    // what this pack can be cut by (keys it can produce)
    PackRows aggregate(PackQuery query);                // the one data call: sums per (dimension keys, time bucket)
    default Optional<Drill> drill(DrillRequest r) { return Optional.empty(); }  // how a cell maps to documents
}

public record MetricDef(
    String id,                  // "sales.net_revenue"
    String label, String description, String caveat,     // human text, shown to the user
    Unit unit,                  // MONEY | QUANTITY | COUNT | RATIO | PERCENT | DAYS | HOURS
    Additivity additivity,      // ADDITIVE | SEMI_ADDITIVE (balances: add across places, not across time) | DISTINCT | NON_ADDITIVE
    Domain domain,              // SALES | PROFIT | FINANCE | INVENTORY | PURCHASING | CUSTOMER  -> the permission family
    Sensitivity sensitivity,    // OPERATIONAL | COMMERCIAL | FINANCIAL | PERSONAL
    Set<String> dimensions,     // ids the metric may be cut by
    PlaceAttribution place,     // PLACE_STAMPED | ORG_LEVEL | MIXED  -> who may see it
    Readiness readiness,        // R0..R3, shown in the catalogue
    int version) {}             // bumped when the definition changes

public record PackQuery(
    UUID organizationId, Set<String> metrics, List<String> groupBy,       // dimension keys to group on
    List<KeyFilter> filters,                                              // key sets (already resolved by the owning pack)
    TimeSpan span, Grain grain, ZoneId zone,                              // [from, to) in the org zone, bucket size
    PlaceFilter places,                                                   // ALL | these location ids | none; + includeOrgLevel
    int rowLimit) {}

public interface DimensionSource {                      // implemented by customer, catalog, supplier, identity, organization
    String dimension();                                 // "product", "customer", "user", "location", "org_unit"...
    Map<String, MemberLabel> labels(UUID organizationId, Collection<String> keys);
    Set<String> keysWhere(UUID organizationId, AttributeFilter filter);   // "category in (...)" -> product ids
    Map<String, Map<String,String>> attributes(UUID organizationId, Collection<String> keys, Set<String> attrs);
}
```

`PlaceFilter` is a plain value (`all` / ids / `includeOrgLevel`) because `platform` cannot import `organization`; the engine, which may import `organization`, converts a `LocationReach` into it.

### 5.4 The semantic model

| Concept | Definition |
|---|---|
| **Metric** | A named, versioned number. *Base* metrics are produced by a pack (`sales.net_revenue`, `gl.expense`, `stock.quantity_on_hand`). *Derived* metrics are formulas over other metrics (`sales.gross_profit = sales.net_revenue - sales.cogs`, `sales.gross_margin = safe_div(gross_profit, net_revenue)`, `sales.avg_selling_price`). |
| **Dimension** | A way to cut: `time.*` (hour, day, week, month, quarter, fiscal period, year, weekday, hour of day), `place.*` (organization, org unit at depth N, location, location type, district), `product.*` (product, category, brand, pack size, perishable), `customer.*` (customer, category, price category, stage, source, district, account manager), `supplier.*`, `account.*` (GL account, group, type, cost behaviour), `user`, `payment_method`, `reason`, `batch`, `expiry_bucket`, `age_bucket`, `status`. Each dimension has a key type, labels, optional hierarchy levels and the packs that can produce it. |
| **Conformed dimensions** | `time`, `place`, `product`, `customer`, `supplier`, `user` use the same keys in every pack (a business-day date in the organization zone; the stamped `location_id` / `org_unit_id`; the catalog's product id ...). That is what allows revenue (sales) and expense (ledger) to share one chart. |
| **Date selection** | What the user picked, resolved server-side into a concrete `[from, to)` pair in the organization's zone. Modes: **`DAY`** (one date), **`RANGE`** (a from-date and a to-date, both inclusive, picked on a calendar), **`AS_OF`** (the position at the end of one date: balances, stock, aging), **`FISCAL`** (a fiscal year, quarter or month picked from the real calendar), **`PRESET`** (`TODAY`, `YESTERDAY`, `THIS_WEEK`, `LAST_WEEK`, `LAST_7_DAYS`, `LAST_30_DAYS`, `THIS_MONTH`, `LAST_MONTH`, `THIS_QUARTER`, `LAST_QUARTER`, `THIS_FISCAL_YEAR`, `YEAR_TO_DATE`, `ROLLING_12_MONTHS`), **`ROLLING`** (the last N days, weeks, months), **`EVENT`** (an owner-defined window such as Eid). Every metric, analyzer and report declares which modes it accepts, so the screen shows the right picker (section 5.17). The resolved range is returned with every result so a saved view is reproducible. |
| **Comparison** | `NONE`, `PREVIOUS_PERIOD`, `SAME_PERIOD_LAST_YEAR`, `SAME_WEEKDAY_LAST_WEEK`, `TO_DATE_ALIGNED` (month to date against the same *elapsed days* of last month), `CUSTOM`. Each comparison column carries value, prior value, absolute and relative change. A period still in progress is flagged `partial`. |
| **Filter / Segment** | A filter restricts a dimension (`IN`, `NOT_IN`, `EQ`, `RANGE`, `TOP_N_BY`). A *segment* is a named, reusable filter set on an entity ("retail customers in Dhaka", "perishable products"). |
| **Query** | `metrics[]`, `dimensions[]`, `period`, `compare`, `filters[]`, `segment`, `sort[]`, `limit`, `others` (fold the tail into "Other"), `totals`, `post[]` (share of total, rank, running total, moving average, index vs average), `places` (narrowing only). |
| **Result** | Column schema (label, unit, format hint, metric version), rows, optional totals row and comparison columns, and a `meta` block: resolved period and zone, scope (`"3 of 5 locations"`), freshness (watermark), tier used, caveats, truncation, and `partialPeriod`. |

Decimal numbers are JSON strings (`DecimalJsonConfig`, core plan 19f.1); ratios are decimals (`"0.2143"`), formatted by the client as percentages.

### 5.5 The query pipeline

1. **Validate**: the metrics and dimensions exist, are compatible, and the query is within limits (at most 3 dimensions, a period appropriate to the grain, a row cap). Unknown *or unauthorised* ids give the same `ANALYTICS.UNKNOWN_METRIC` / `UNKNOWN_DIMENSION` (rule 16).
2. **Authorise and scope**: for each metric's domain the engine requires the matching `ANALYTICS.*_READ` permission and computes the **places the caller may see** from the grants (`CurrentUser.scopesHolding` -> `LocationReachQuery`, a super admin sees everything), narrowed - never widened - by the request. Place-stamped metrics are limited to those locations; organization-level metrics (supplier invoices, manual journals) require an organization-scope grant.
3. **Resolve time**: preset -> concrete `[from, to)` in the organization zone with its week start, weekend, business-day start and fiscal calendar; resolve the comparison period.
4. **Resolve filters**: attribute filters on a dimension another pack owns (`category in (...)`) are turned into key sets by that pack's `DimensionSource` (`keysWhere`), then passed as plain key filters to the fact packs.
5. **Plan**: group the requested base metrics by pack; push down grain, places, filters, row limit; pick the tier (section 5.11).
6. **Execute** each pack inside one **read-only, repeatable-read snapshot** (so revenue and the ledger agree to the row), on the analytics connection pool, under a statement timeout.
7. **Merge** pack results on the conformed keys; **late-bind attributes** (group by category = group by product in the pack, then map product -> category through the catalog and re-sum; valid because the measure is additive).
8. **Derive**: evaluate derived metrics (formulas) cell by cell on the merged rows; compute totals from base sums, never from rows of ratios.
9. **Compare and post-process**: comparison columns, share of total, rank, running total, moving average, top-N with an "Other" row.
10. **Label**: resolve member labels through `DimensionSource`; attach units, versions, caveats, scope and freshness.
11. **Cache** (section 5.12) and return.

### 5.6 Time, calendar and "today"

- All bucketing is `occurred_at AT TIME ZONE <organization zone>`; "today" is the organization's current business day (`day_starts_at`, default `00:00`), never UTC. Bangladesh has no daylight saving, but the code does not assume it.
- **Week** starts on the day in the setting `organization.week.starts_on` (default **Saturday**), with `organization.week.weekend_days` (default **Friday**) and the business-day start `organization.business_day.starts_at` - all editable on screen (plan 42). Months and quarters follow the organization's fiscal year (`fiscal_year_start_month`); the accounting fiscal-period table remains the authority for *open / closed* status, shown as `final` / `provisional` in results.
- **Dense series**: the engine fills missing buckets with `generate_series` so a quiet Friday appears as zero, not as a gap.
- **Business events** (`analytics.calendar_event`): the owner records Eid, Ramadan, Pohela Boishakh, campaigns, closures with date ranges; charts annotate them, comparisons can use an event window, and seasonality metrics (SL-033, SL-034) use them. No external calendar feed.
- A **backdated** document (an `occurred_at` earlier than its `created_at`) simply lands in its business day; the live tier is correct by construction and the rollup tier re-rolls that day (section 5.11).

### 5.7 Places, regions and branches

- A fact's place is the **stamped** `location_id` / `org_unit_id` (rule 19). Dimensions: `place.location` (with parent levels), `place.org_unit@N` (the ancestor of the stamped unit at depth N), `place.location_type`, `place.district` (address).
- **"Region" is not a code concept** (rule 20): the owner chooses which org-unit depth to call a region in the setting `analytics.labels.org_unit_levels` (a label such as "Region" for depth 1, "Branch" for depth 2) - the engine only knows depths.
- **Rollups use today's structure** by default (a branch moved from region A to region B moves its whole history with it - a "type 1" view, stated in the result). The as-recorded view (group by the stamped unit itself, no roll-up) is always available. A true historical hierarchy (daily structure snapshots) is an option for later (D16).
- A viewer with a grant at one branch sees that branch; at a region, every branch under it (the `LocationReach` rule that already governs `SALES.READ` lists); at the organization, everything including organization-level facts. The result's `scope` tells them which.

### 5.8 Additivity, ratios, units, nulls

- **ADDITIVE** (revenue, quantity, cost): sums across anything. **SEMI_ADDITIVE** (stock value, receivables, cash balance): sums across places and products, but across *time* the engine takes the last value in the bucket, not the sum. **DISTINCT** (active customers, products sold): cannot be added across buckets - the pack exposes it at the grain where it is valid (or the engine recounts from keys) and the planner refuses an unsound roll-up. **NON_ADDITIVE** (ratios, averages, ASP): only ever derived.
- **Units**: a `QUANTITY` metric grouped without `product` is returned **per base unit** (one column per unit, or a row per unit), never as a single mixed sum; the response says so.
- **Formula grammar** (derived metrics): `+ - * /`, comparison, `if(c,a,b)`, `coalesce`, `abs`, `round`, `min`, `max`, `safe_div(a,b)`; references `@sales.net_revenue`; built-in parameters `days_in_period`, `elapsed_days`, `business_days`; no loops, no user functions. Arithmetic is `BigDecimal` (scale 10, `HALF_EVEN`); division by zero is null, never an error. Formulas are validated when the registry loads, and again for any owner-defined calculated metric (slice S7).

### 5.9 Attribute roll-ups and dimension caches

Fact packs return **keys** (`product_id`, `customer_id`, `user_id`). The engine asks the owning `DimensionSource` for labels and attributes in one batched call per dimension per query. Attribute maps are cached by `(dimension, organization, version)` where `version` is the newest `updated_at` the source reports, so a renamed category appears on the next query. This is the price of the boundary rule (the sales pack cannot join `catalog.product`), and it is cheap: a few hundred to a few thousand members per dimension.

### 5.10 Analyzers

An **analyzer** is a multi-step procedure that runs on top of queries and returns a typed result (not a table): `PARETO` (cumulative share + class), `BRIDGE` (price-volume-mix waterfall between two periods), `CONTRIBUTION` (which members explain a change), `RFM`, `COHORT`, `AGING` (buckets over open items), `FUNNEL`, `FORECAST` (seasonal projection with an error band), `ANOMALY` (unusual for this weekday and season), `BASKET` (support / confidence / lift), `CHURN_RISK`, `STOCK_OUT_RISK`, `REPLENISHMENT`, `WHAT_IF`, `CASH_FORECAST`, `NARRATIVE`. They share the engine's scope, time and caching and are registered like metrics, so a new analyzer is a class, not an endpoint family. Forecasting is deliberately plain statistics (seasonal naive, Holt-Winters, robust z-scores) with the method and error stated in the result.

### 5.11 Tiers: live first, rollups when measured

- **Tier L - live** (ships first): each pack aggregates its own indexed tables at query time inside the snapshot. At this business's volume (requirement A6) that is enough for a month or a year of one metric family; the performance budget below decides when it is not.
- **Tier R - incremental daily rollups** (designed now, built when a budget is missed): the *same* pack SQL, run for a day range, writes `analytics.r_*` tables keyed by day and the pack's dimension keys. A scheduled job per pack and organization reads rows with `created_at` (or `journal_entry.created_at`) newer than a watermark **minus a safety margin**, collects the *affected business days* (including backdated ones), and **recomputes those whole days** (delete the day's cells, insert the new ones, one transaction). Recomputing a day is idempotent and order-insensitive, so late commits, retries and overlapping runs converge; ledgers are append-only so there is nothing to invalidate. A `HYBRID` plan reads closed days from the rollup and **today live**. Distinct counts live in a table at the grain where they are additive (invoice headers, not lines).
- **Always built, because history cannot be replayed cheaply: `stock_position_day`** - one row per location and product per day with closing quantity and value, computed forward from the previous day plus the day's movements. It feeds stock value history, days of cover, turnover, dead stock and expiry trends.
- **Budgets (decision D12):** scorecard of 10 KPIs for the current month in under 300 ms (p95); one metric by day over a year by place in under 1 s; any interactive query in under 3 s; a heavy analyzer (cohort, basket) in under 10 s, queued if necessary. Measured on a synthetic organization (5 branches, 18 months, about 1 million ledger lines) generated by `AnalyticsDemoData`.

### 5.12 Guardrails and caching

- Dedicated Hikari pool `analytics` (size 3, separate from the application pool of 20), `SET LOCAL statement_timeout = '15s'`, `SET TRANSACTION READ ONLY`, a semaphore of 4 concurrent queries with a short queue; overflow answers `ANALYTICS.BUSY` (429 with `Retry-After`). No `FOR UPDATE`, no advisory locks.
- Limits: 3 dimensions, 5 000 rows (`TOO_MANY_ROWS` suggests narrowing), hour grain only for periods up to 31 days, exports up to 100 000 rows.
- Cache: in-process, keyed by `(query fingerprint, organization, scope hash, metric versions)`, time-to-live 30 seconds for periods that include today and 10 minutes for closed periods, invalidated when a pack's freshness watermark moves. The scope hash is part of the key so one viewer's cached result is never served to another. No Redis (CLAUDE.md); a small dependency such as Caffeine is justified in the slice that adds it, or a `ConcurrentHashMap` with expiry is used instead.

### 5.13 Saved objects (all derived configuration, none authoritative)

`SavedReport` (a query + presentation hints), `Dashboard` (a grid of widgets, each a saved query or analyzer, with global date / place filters like Google Analytics), `Segment`, `Target`, `AlertRule`, `AlertEvent`, `CalendarEvent`, `OrgSetting`, `DimensionAlias`. Rules for all of them:
- **A shared object runs with the viewer's rights, never the author's.** A manager who saves a profit report and shares it does not thereby show profit to a clerk; the clerk's run simply omits or refuses what they may not see.
- Visibility is `PRIVATE` or `ORGANIZATION`; sharing needs `ANALYTICS.REPORT_SHARE`; an object you cannot see is 404 (rule 16).
- Creates accept `Idempotency-Key`; updates require `If-Match`; every object carries `@Version`, `created_by`, audit entries on change.
- Each stores the metric **versions** it was authored against; a run warns when a definition has changed since.
- **Templates** shipped in code (Owner overview, Sales, Profit, Cash and credit, Inventory and expiry, Customers, Branch comparison, Suppliers and payables) are read-only and copyable.

### 5.14 Targets, alerts, insights

- **Target**: a number for a metric, a place (or the organization) and a period (day / week / month / quarter / year), set by `ANALYTICS.TARGET_MANAGE`. Attainment and **pace** (required daily run-rate for the rest of the period vs. the current one) are ordinary derived metrics. Targets are operational ("branch X, 4 lakh a day"); **budgets** (plan 41) are account-based financial plans - they are different objects on purpose.
- **Alert rule**: metric + filters + place + condition (`<`, `>`, change greater than x % vs. baseline, "no sales for n hours during opening hours", "stock value expiring within 3 days above y") + schedule. A scheduled evaluator (like the existing sweepers) writes append-only `AlertEvent` rows; delivery is an **in-app inbox** now; e-mail, SMS, push are a later channel (D11). An alert is evaluated with the *rule owner's current scope*, so removing someone's access silences their alerts.
- **Insights**: the `NARRATIVE` analyzer turns bridge, anomaly and trend results into sentences ("Revenue is up 12 % on last Saturday, driven by Mirpur (+4.1 lakh); ghee margin fell 1.8 points as its cost rose 6 %").

### 5.15 Security model

| Concern | Rule |
|---|---|
| Permission | One family `ANALYTICS.*` (section 8.3), by domain, so a branch manager can see sales without seeing profit (`PROFIT_READ`) and a salesperson can see their own place's volumes without customer analytics. |
| Scope | Place-stamped metrics: only the locations the caller's grants reach. Organization-level facts: only organization-scope holders. Totals are totals *within the caller's access*, labelled so. |
| Rule 16 | Unknown, unauthorised and out-of-scope metric / dimension / object ids answer identically. A place outside the reach is *absent from the result*, not an error. |
| Rule 12 | Checked in the application service (`AnalyticsQueryService`), not the controller. |
| Super admin | Bypass applies to permission and scope as everywhere; R6 hides super-admin accounts from user labels for others. |
| Exports and drill | Run through the same pipeline; a drill link never contains an id the viewer could not already read. |
| Audit | Saved-object changes, target changes, alert changes, exports and rebuilds are audited; ordinary queries are metered (Micrometer) not logged row by row. |

### 5.16 Explainability and observability

- `GET /analytics/metrics/{id}` returns the definition, formula, unit, additivity, source, version history, readiness and caveats; every result cell can show "how is this computed".
- Metrics: query duration and rows per pack and tier, cache hit ratio, queue depth, rollup lag, rows refreshed, rejected queries. A freshness gauge and a reconciliation gauge per organization feed the existing alerting plan.
- The **data-quality KPIs** (DQ-001 to DQ-015) are part of the product: revenue = ledger revenue, delivery cost = ledger COGS, stock value = ledger inventory (control #10), receivable control = sum of customers, stock balances = movements (control #2), trial balance = 0 (control #3). A drift is shown on the owner's screen, not discovered by an accountant.

---

### 5.17 The report library and date picking

A **report** is a named, parameterised question with a declared **date mode**, so every report opens with the right picker.

- **Definition** (in code, like a metric): `key` (`RP-S01`), title, category, description, `dateModes` (the modes it accepts: `DAY`, `RANGE`, `AS_OF`, `FISCAL`, `PRESET`), typed **parameters** (place, product, category, customer, segment, supplier, account, payment method, user, status, "days without a purchase" ...), allowed **comparison** options, **output** kinds (`TABLE`, `CHART`, `STATEMENT`), export formats, the permissions it needs, and the owning module. The catalogue's section RP lists the 52 standard reports with their date mode and parameters; the books' statements are on the list too and open the accounting endpoints.
- **Date picking rules.** `RANGE`: from and to are dates in the organization's zone, `from <= to`, both inclusive, bounded below by the first fiscal year (or the first fact) and above by today (forward ranges only where the report is about what is *due*), and by a maximum span per grain. `AS_OF` and `DAY` take one date. `FISCAL` offers the real fiscal years, quarters and months, with their open / closed status. `GET /analytics/periods/presets?organizationId` returns the labelled choices and the earliest / latest selectable dates, so a screen builds its picker from the server and never from a hard-coded list; `GET /ledger/date-presets` (plan 41) is the same resolver.
- **Library endpoints.** `GET /analytics/reports/library` lists what the caller may run (permission-filtered, feature-filtered); `POST /analytics/reports/library/{key}/run` takes the parameters and the date selection and returns the same result shape as `/query`. A user can **save any run as their own report** (name, parameters, presentation), schedule it for export (S9), or add it to a dashboard.
- **Customisation without code:** parameters have defaults the owner sets; a saved report is a customised copy of a library report (extra filters, other metrics, other grouping); dashboards and close packs (plan 41) are lists of library report keys; the standard layouts of statements are clonable (plan 41 F4b); organization labels and thresholds come from settings (plan 42); **custom dimensions** (below) add new ways to cut without a release.
- **Custom dimensions.** Ledger dimensions come from plan 43 X2 (cost centre, vehicle, route ... with validated values) and appear here automatically. Beyond those, `product.attributes` holds free key / value tags; an owner can declare, in the setting `analytics.custom_dimensions`, "cut by `route` = `journal_line.dimensions.route`" or "by `grade` = `product.attributes.grade`"; the owning pack reads the tag, the engine treats it as an ordinary dimension (filter, group, label), and it appears in the catalogue. Declared in data, validated against the tag's type, audited like any setting. (Custom *fields* with their own screens are a different, larger feature, decision D-C3 of plan 42.)

## 6. Fact families and packs

| Pack (module) | Facts (grain) | Source | Key handling |
|---|---|---|---|
| **sales** | `invoice_line` (revenue, quantity, cost, user), `invoice` (count, AOV, hour), `order_line` (booked, backlog, scheduled), `delivery_line` (delivered, on-time, lag, signed), `receipt` (collections by method), `recurring` (standing-order adherence) | `sales_invoice(_line)`, `delivery(_line)`, `sales_order(_line)`, `customer_receipt`, templates | Cost per invoiced line = the linked `delivery_line.unit_cost × quantity`. Reversed delivery pairs are excluded from "invoiced" and signed in "delivered" (C6). |
| **gl** (accounting) | `ledger_line` (signed amount by account, place, partner, source type), `balance` (as-of, semi-additive), statements, **expense vouchers and recurring commitments**, **budget lines**, open items for aging (all plan 41) | `journal_entry`, `journal_line`, `account`, `payment_allocation` | Organization filter via the entry; closing entries (plan 41) carry a distinct source type and are excluded from P&L metrics. |
| **stock** (inventory) | `movement` (signed qty, signed value, type, reason, batch), `position_now` (live from `stock_balance`), `position_day` (snapshot), `batch_expiry`, `transfer`, `count` | `stock_movement`, `stock_balance`, `batch`, `stock_transfer(_line)`, `stock_count(_line)` | Signed ledger; as-of value = Σ `total_cost` up to the instant; the snapshot table makes history cheap. |
| **purchasing** | `receipt_line`, `direct_line`, `order_line` (open, fill rate), `invoice` (payable, due), `payment` | `goods_receipt(_line)`, `direct_purchase(_line)`, `purchase_order(_line)`, `supplier_invoice(_line)`, `supplier_payment` | Invoices and payments are organization-level facts (C7). |
| **customer** | profile attributes, CRM funnel counts, interactions; open exposure through accounting's published exposure query | `customer`, addresses, interactions | Labels and attribute filters through `DimensionSource`; no revenue here. |
| **catalog / supplier / identity / organization** | dimensions only: labels, attributes, hierarchy | their own masters | `identity` honours R6 in labels. |
| **budget** (plan 41) | `budget_line` (amount by account, period, place) | accounting budget tables | Semi-additive across versions: the approved version only. |

---

## 7. Schema (sketch - final DDL is frozen at each slice's approval; migration numbers are assigned at merge, after plan 39's V20-V22 if that lands first)

All tables `analytics.*`, UUIDv7 keys, `timestamptz`, `numeric(19,4)` / `numeric(19,6)`, enums as `varchar` + `CHECK`, no cross-module foreign keys, forward-only migrations, indexes created the safe way.

```sql
-- Slice S0: the one analytics-owned table the engine reads (business events annotate charts and define comparison windows)
CREATE SCHEMA IF NOT EXISTS analytics;

-- No settings tables here: week start, weekend, thresholds, labels and defaults are settings in the configuration platform (plan 42).
CREATE TABLE analytics.calendar_event (
    id uuid PRIMARY KEY DEFAULT uuidv7(), organization_id uuid NOT NULL,
    name varchar(120) NOT NULL, kind varchar(20) NOT NULL,           -- HOLIDAY | FESTIVAL | CAMPAIGN | CLOSURE | OTHER
    starts_on date NOT NULL, ends_on date NOT NULL, notes varchar(500),
    status varchar(20) NOT NULL DEFAULT 'ACTIVE', created_at timestamptz NOT NULL DEFAULT now(), created_by uuid,
    updated_at timestamptz NOT NULL DEFAULT now(), updated_by uuid, version bigint NOT NULL DEFAULT 0,
    CONSTRAINT calendar_event_dates CHECK (ends_on >= starts_on)
);

-- Slice S7/S8: saved objects (sketch)
CREATE TABLE analytics.saved_report (
    id uuid PRIMARY KEY DEFAULT uuidv7(), organization_id uuid NOT NULL, owner_account_id uuid NOT NULL,
    name varchar(160) NOT NULL, description varchar(500), visibility varchar(20) NOT NULL DEFAULT 'PRIVATE',
    query jsonb NOT NULL, presentation jsonb NOT NULL DEFAULT '{}', metric_versions jsonb NOT NULL DEFAULT '{}',
    status varchar(20) NOT NULL DEFAULT 'ACTIVE', created_at timestamptz NOT NULL DEFAULT now(), created_by uuid,
    updated_at timestamptz NOT NULL DEFAULT now(), updated_by uuid, version bigint NOT NULL DEFAULT 0
);
CREATE TABLE analytics.dashboard (...);                 -- layout jsonb, global_filters jsonb, template_key (null = user-made), visibility
CREATE TABLE analytics.segment (...);                   -- entity (CUSTOMER|PRODUCT|SUPPLIER|LOCATION), definition jsonb
CREATE TABLE analytics.target (
    id uuid PRIMARY KEY DEFAULT uuidv7(), organization_id uuid NOT NULL, metric_id varchar(100) NOT NULL,
    scope_type varchar(20) NOT NULL, scope_id uuid NOT NULL,      -- ORGANIZATION | ORG_UNIT | LOCATION
    period_kind varchar(10) NOT NULL, period_start date NOT NULL, amount numeric(19,4) NOT NULL,
    note varchar(300), created_at timestamptz NOT NULL DEFAULT now(), created_by uuid,
    updated_at timestamptz NOT NULL DEFAULT now(), updated_by uuid, version bigint NOT NULL DEFAULT 0,
    CONSTRAINT target_unique UNIQUE (organization_id, metric_id, scope_type, scope_id, period_kind, period_start)
);
CREATE TABLE analytics.alert_rule (...);                -- metric, filters jsonb, scope, condition jsonb, schedule, severity, status, last_state
CREATE TABLE analytics.alert_event (...);               -- append-only (platform.forbid_mutation) except acknowledgement columns on a separate table

-- Slice S4 (always): the snapshot history cannot do without
CREATE TABLE analytics.stock_position_day (
    organization_id uuid NOT NULL, day date NOT NULL, location_id uuid NOT NULL, product_id uuid NOT NULL,
    closing_quantity numeric(19,6) NOT NULL, closing_value numeric(19,4) NOT NULL,
    PRIMARY KEY (organization_id, day, location_id, product_id)
);
-- Slice S9, only if a budget is missed: r_sales_day, r_sales_invoice_day, r_gl_day, r_stock_day, r_purchase_day ...
CREATE TABLE analytics.refresh_watermark (
    pack_id varchar(40) NOT NULL, organization_id uuid NOT NULL, family varchar(60) NOT NULL,
    watermark timestamptz NOT NULL, last_run_at timestamptz, last_rows bigint, last_error text,
    PRIMARY KEY (pack_id, organization_id, family)
);
```

Indexes the packs need (`sales_invoice (organization_id, occurred_at)`, `delivery_line` and ledger covering indexes, `journal_line (account_id, occurred_at)` or an entry-side index) are proposed with evidence (`EXPLAIN`) in the slice that uses them; no index is added speculatively (spec section 7.4 and the existing audit practice).

---

## 8. API surface

Prefix `/api/v1/analytics`. All responses follow the existing conventions (decimals as strings, `Problem` bodies, `X-Correlation-Id`, OpenAPI contract rules, rule 16 for out-of-scope).

### 8.1 Endpoints

| Method | Path | Purpose | Notes |
|---|---|---|---|
| GET | `/catalog?organizationId` | Metrics, dimensions, analyzers, presets and comparisons the caller may use, with labels, units, domain, version, readiness, caveats | Permission-filtered; drives query builders |
| GET | `/metrics/{id}` | One definition: formula, source, versions, caveats | |
| POST | `/query` | Run a query (body in section 8.2) | A safe read sent as POST because of the body; no `Idempotency-Key` (to be added to the contract table in `OpenApiContractIT` as a read) |
| GET | `/periods/resolve?organizationId&preset&from&to&compare` | The concrete ranges a date selection means today | So a client can label and a saved view can be reproduced |
| GET | `/periods/presets?organizationId` | Labelled preset and fiscal choices, earliest and latest selectable dates | Builds every date picker from the server (section 5.17) |
| GET | `/reports/library` · POST `/reports/library/{key}/run` | The 52-report standard library: list, and run with parameters + date selection | Same pipeline, scope and result shape as `/query` |
| POST | `/analyze/{analyzer}` | Run an analyzer (pareto, bridge, rfm, cohort, aging, funnel, forecast, anomaly, basket ...) | Same scope pipeline |
| GET | `/dashboards/templates` · GET/POST `/dashboards` · GET/PUT/DELETE `/dashboards/{id}` | Dashboards | Create: `Idempotency-Key`; update: `If-Match` |
| POST | `/dashboards/{id}/run` | Run every widget in one call with global period / place overrides | Per-widget errors do not fail the dashboard |
| GET/POST/PUT/DELETE | `/reports`, `/reports/{id}` · POST `/reports/{id}/run` | Saved reports | |
| GET/POST/PUT/DELETE | `/segments`, `/segments/{id}` | Segments | |
| GET/PUT/DELETE | `/targets` | Targets by metric, place, period; `GET` returns attainment | `TARGET_MANAGE` |
| GET/POST/PUT/DELETE | `/alerts`, `/alerts/{id}` · GET `/alerts/events` · POST `/alerts/events/{id}/ack` | Alert rules and the in-app inbox | |
| GET | `/insights?organizationId&period&placeId` | Narrative highlights for a period | |
| POST | `/export` | Run a query and stream CSV / XLSX | `ANALYTICS.EXPORT`; audited; row cap |
| GET/POST/PUT/DELETE | `/events` | Business events (Eid, campaigns, closures) | `ANALYTICS.ADMIN`. Week start, weekend, thresholds, labels and custom dimensions are **settings** (plan 42), not endpoints here |
| GET | `/status` | Freshness per pack, lag, last refresh, reconciliation state | |
| POST | `/rebuild` | Rebuild rollups for a range | Super admin / `ANALYTICS.ADMIN`; audited |

### 8.2 A query, concretely

```json
POST /api/v1/analytics/query
{
  "organizationIds": ["0190..."],
  "metrics": ["sales.net_revenue", "sales.gross_profit", "sales.gross_margin", "sales.avg_selling_price"],
  "dimensions": ["place.org_unit@1", "time.week"],
  "period": { "preset": "LAST_30_DAYS" },
  "compare": { "mode": "SAME_PERIOD_LAST_YEAR" },
  "filters": [ { "dimension": "product.category", "op": "IN", "values": ["0190...a1"] } ],
  "sort": [ { "metric": "sales.net_revenue", "direction": "DESC" } ],
  "limit": 10, "others": true, "totals": true,
  "post": ["share_of_total", "rank"]
}
```

```json
{
  "columns": [ { "id": "place.org_unit@1", "label": "Region" }, { "id": "sales.net_revenue", "label": "Net revenue", "unit": "MONEY", "version": 3 }, "..." ],
  "rows": [ { "place.org_unit@1": { "key": "0190...", "label": "Dhaka" }, "sales.net_revenue": { "value": "4812300.0000", "compare": "4120000.0000", "delta": "692300.0000", "deltaPct": "0.1680", "shareOfTotal": "0.4127", "rank": 1 }, "..." } ],
  "totals": { "...": "..." },
  "meta": {
    "period": { "from": "2026-09-21", "to": "2026-10-21", "zone": "Asia/Dhaka", "partial": true },
    "compare": { "from": "2025-09-22", "to": "2025-10-22", "label": "same period last year" },
    "scope": { "organizations": 1, "locationsVisible": 3, "locationsTotal": 5, "includesOrganizationLevel": false },
    "freshness": { "asOf": "2026-10-20T11:42:07Z", "tier": "LIVE" },
    "caveats": [ "Revenue is before returns and discounts, which the system does not record yet." ],
    "truncated": false
  }
}
```

### 8.3 Permissions (new family; scope `ORGANIZATION`, `ORG_UNIT` or `LOCATION`)

| Code | Allows |
|---|---|
| `ANALYTICS.SALES_READ` | Revenue, orders, quantities, prices, service levels, place and product views (no cost) |
| `ANALYTICS.PROFIT_READ` | Cost, margin, profit metrics (any metric whose sensitivity is FINANCIAL because it exposes cost) |
| `ANALYTICS.FINANCE_READ` | Ledger-based figures: expenses, cash, balances, statements, budgets (organization-level unless place-stamped) |
| `ANALYTICS.INVENTORY_READ` | Stock value, cover, expiry, losses, transfers, counts |
| `ANALYTICS.PURCHASING_READ` | Spend, suppliers, lead times, payables |
| `ANALYTICS.CUSTOMER_READ` | Customer-level analytics (RFM, lifetime value, ranking, funnel, receivables by customer) |
| `ANALYTICS.REPORT_MANAGE` | Create and edit one's own saved reports, dashboards, segments |
| `ANALYTICS.REPORT_SHARE` | Share them with the organization |
| `ANALYTICS.TARGET_MANAGE` | Set targets |
| `ANALYTICS.ALERT_MANAGE` | Create alert rules |
| `ANALYTICS.EXPORT` | Export results |
| `ANALYTICS.ADMIN` | Settings, calendar events, level labels, rebuild, status |

The generated `docs/core/api/permission-catalog.md` gains the family when it is built; the platform-wide role rules (R1-R7, plan 38) apply unchanged to granting it (an organization admin may grant only what they hold).

### 8.4 Error codes (new enum `AnalyticsError`, generated into the catalog)

`ANALYTICS.UNKNOWN_METRIC` · `UNKNOWN_DIMENSION` · `DIMENSION_NOT_AVAILABLE` (that metric cannot be cut that way) · `INVALID_PERIOD` · `INVALID_COMPARISON` · `INVALID_FILTER` · `FORMULA_INVALID` · `TOO_MANY_DIMENSIONS` · `TOO_MANY_ROWS` · `PERIOD_TOO_LONG_FOR_GRAIN` · `QUERY_TIMEOUT` · `BUSY` (429) · `EXPORT_TOO_LARGE` · `REPORT_NOT_FOUND` · `DASHBOARD_NOT_FOUND` · `SEGMENT_NOT_FOUND` · `TARGET_INVALID` · `ALERT_INVALID` · `REFRESH_IN_PROGRESS`. An unauthorised object is the corresponding `*_NOT_FOUND` (rule 16).

---

## 9. Files (by path; created when their first file exists, per guide section 1)

```
core/src/main/java/com/oakebase/
  platform/api/analytics/            MetricPack, MetricDef, DimensionDef, DimensionSource, PackQuery, PackRows, TimeSpan,
                                     Grain, PlaceFilter, KeyFilter, AttributeFilter, Unit, Additivity, Domain, Sensitivity,
                                     Readiness, Drill*, MemberLabel
  analytics/package-info.java
  analytics/internal/
    engine/            (pure Java, no Spring; deviation from guide section 1, stated: it is the module's core and the part most worth testing in isolation)
      registry/        MetricRegistry, DimensionRegistry, FormulaParser, FormulaEvaluator
      time/            DateSelection, PeriodResolver, ComparisonResolver, BusinessCalendar, PresetCatalog
      report/          ReportDefinition, ReportLibrary, ReportParameter (the 52 standard reports)
      plan/            QueryPlanner, PackPlan, TierChooser
      exec/            Executor, Merger, AttributeBinder, Deriver, PostProcessors
      analyzer/        Pareto, Bridge, Contribution, Rfm, Cohort, Aging, Funnel, Forecast, Anomaly, Basket, ...
    domain/            CalendarEvent, SavedReport, Dashboard, Segment, Target, AlertRule, AlertEvent (aggregates)
    error/             AnalyticsError
    permission/        AnalyticsPermission (+ catalog bean)
    persistence/       repositories for the above
    service/           AnalyticsQueryService, AnalyzerService, DashboardService, ReportService, SegmentService, TargetService,
                       AlertService, InsightService, ExportService, SettingsService, StatusService (@Transactional lives here)
    job/               RollupRefresher, StockSnapshotJob, AlertEvaluator
    web/               AnalyticsController, DashboardController, ReportController, TargetController, AlertController, SettingsController
    web/request|view/  records
  sales/internal/analytics/          SalesMetricPack, SalesFacts (SQL), SalesDrill
  accounting/internal/analytics/     GlMetricPack, GlFacts, AccountDimensionSource
  inventory/internal/analytics/      StockMetricPack, StockFacts, StockSnapshotWriter
  purchasing/internal/analytics/     PurchasingMetricPack, PurchasingFacts
  customer/internal/analytics/       CustomerDimensionSource, CrmMetricPack
  catalog/internal/analytics/        ProductDimensionSource
  supplier/internal/analytics/       SupplierDimensionSource
  organization/internal/analytics/   PlaceDimensionSource (org-unit depth, location, district)
  identity/internal/analytics/       UserDimensionSource (R6-safe labels)
core/src/main/resources/db/migration/   V<n>__analytics_*.sql   (one concern per file)
core/src/test/java/.../analytics/       engine unit tests; <Module>PackIT (raw-SQL seeded); AnalyticsReconciliationIT; AnalyticsScopeIT;
                                        AnalyticsDemoData (dev profile) ; ArchUnit changes in ModuleBoundaryTest
docs/core/api/analytics-catalog.md      GENERATED by AnalyticsCatalogTest (like the error and permission catalogs)
docs/shared/ANALYTICS-GUIDE.md          the frontend's guide: definitions, query model, scope behaviour, caveats
docs/shared/threads/B-0xx-analytics-*.md   contract threads per slice
```

---

## 10. Slices (one at a time; each ends with what changed, how to verify by hand, what is next, then waits)

| Slice | Content | Value to the owner | Est. |
|---|---|---|---|
| **S0 Foundations** | `platform/api/analytics` contract; module skeleton and ArchUnit matrix; permission family; error enum; `calendar_event` (settings come from plan 42); `AnalyticsDemoData` (deterministic synthetic organization: 2 regions, 5 branches, ~300 products, 18 months, reversals, backdated entries, expiries, losses); `make seed-analytics` | none visible; the ground is flat and testable | 1.5 d |
| **S1 Engine core** | Registry, formula evaluator, period / comparison / calendar resolver, planner, executor (live), merger, deriver, post-processors, scope -> `PlaceFilter`, attribute binder, bulkhead + timeout + cache; `GET /catalog`, `POST /query`, `GET /periods/resolve`; **sales pack v1** (revenue, quantity, invoices, cost, gross profit, margin, ASP, AOV by time / place / product / customer / user) and the dimension sources it needs (place, product, customer, user) | `POST /query` answers "revenue and profit by branch by week, vs last year" | 4-5 d |
| **S2 Owner overview** | Dashboard templates + `POST /dashboards/{id}/run`; the overview tiles OV-01..OV-10 (revenue, profit, cash and bank balance, receivables, payables, stock value and expiring value, orders due, active / new customers, top 5s); gl pack v1 (balances by role); stock pack v1 (positions now, expiry); frontend thread and guide | **the owner's first screen** | 3 d |
| **S3 Sales, profit, products, customers, places** | Full sales pack (orders, backlog, service levels, unbilled deliveries, standing orders, heat maps); analyzers Pareto, Bridge, Contribution, RFM, Cohort; customer pack (CRM funnel, exposure, credit use); place league tables and region roll-ups; DQ-001/002 | sales / profit / customer / branch / region views and "why did profit change" | 6 d |
| **S4 Inventory** | Stock pack complete; `stock_position_day` + snapshot job; days of cover, turnover, dead stock, expiry buckets, losses by reason, shrinkage, transfers, counts; stock-out risk, replenishment suggestions; DQ-003/006 | stock at risk, losses, what to reorder | 3-4 d |
| **S5 Purchasing and payables** | Purchasing pack; supplier dimensions; spend, price trend, variance, lead time, fill rate, supplier scorecard; payables aging (needs plan 41 F5 for due dates on sales, already present on supplier invoices) | supplier and payables view | 3 d |
| **S6 Finance** | GL pack complete over plan 41's outputs: expenses by account / group / place / behaviour, daily and monthly expense, income statement, balance sheet, cash flow, break-even, working-capital ratios, profit bridge; DQ-004/005/007 (budget vs actual, cash runway and forecasts are *finance planning*, deferred to the backlog by the owner on 2026-10-21) | **net profit, daily / fixed / monthly cost, cash, ratios** | 3.5 d (after plan 41 F0-F4) |
| **S7 Saved objects, report library and customisation** | The 52-report library with date modes and parameters, `periods/presets`, reports / dashboards CRUD and sharing, segments, **custom dimensions** from settings, owner-defined calculated metrics (restricted grammar), event calendar hooks | the owner picks a date or a range on any report and builds and keeps their own views | 4.5 d |
| **S8 Targets, alerts, insights** | Targets and pace, alert rules + evaluator + inbox, anomaly + narrative insights | the system tells the owner what needs attention | 3 d |
| **S9 Scale and delivery** | Forecast and what-if analyzers; export (CSV / XLSX) and scheduled report packs (download; e-mail later); **incremental rollup tier if any budget is missed**; `status` and `rebuild` | speed and exports | 3-4 d |
| **S10 Hardening** | module-auditor, definition-of-done-auditor, performance-auditor, concurrency (queries during quick-sale load), security review, docs, `ANALYTICS-GUIDE`, load numbers into `PERFORMANCE.md` | trust | 2 d |

Total about **35-39 working days** of backend (plus plan 42 about 6-7 and plan 41 about 33), with the web work in parallel from S2. The owner has something to look at after S2 (about 10 days) and a complete commercial picture after S3 (about 16 days); finance KPIs follow plan 41. The order is dependency-driven: S1 must precede all; S2-S5 do not need plan 41; S6 does.

## 11. Small additive changes to existing modules (the 12 "R1" KPIs, and two safety fixes)

| # | Change | Module | Needed by |
|---|---|---|---|
| R1-1 | `sales_invoice.payment_terms_days` (stamped from the customer at invoicing) and a derived `due_on` | sales (+ plan 41 F5) | AR aging, overdue, expected collections (FN-026, FN-027, CU-022) |
| R1-2 | `sales_order.channel` (`COUNTER` / `ORDER`), set by quick sale | sales | cash vs credit, counter vs order sales (SL-028, SL-029) |
| R1-3 | Effective-dated product prices (`price_list_history` or `effective_from`) | catalog | price realisation vs list (SL-016, PF-031) |
| R1-4 | `customer_stage_event` (stage, at) | customer | funnel velocity (CU-017) |
| R1-5 | `location.attributes jsonb` (area, headcount, seats ...) | organization | per-area and per-staff KPIs (SL-050, BR-018) |
| R1-6 | Optional `location_id` / `org_unit_id` on `supplier_payment` | purchasing | cash out by branch |
| R1-7 | Indexes the packs prove they need (evidence in each slice) | sales, accounting, inventory | performance |

## 12. Tests (and which of the ten they touch)

- **Reconciliation (touches 2, 3, 9, 10 - and becomes the eleventh):** on a seeded multi-branch scenario with reversals and backdated entries, *analytics revenue = Σ invoices = ledger sales revenue*; *analytics COGS = Σ delivery cost = ledger COGS*; *analytics stock value = Σ stock movements = ledger inventory*; *Σ period = whole*; and **tier equivalence**: for randomised data the rollup tier equals the live tier cell for cell.
- **Scope (touches 6):** a user granted one branch cannot obtain another branch's numbers by any route - metric, dimension, filter, segment, saved report, dashboard widget, alert, drill link, export, cached result; an organization-level fact is invisible to them; a metric they lack the domain permission for is `UNKNOWN_METRIC`. Parameterised across every metric in the registry.
- **Time:** week start Saturday, weekend Friday, month and fiscal boundaries in `Asia/Dhaka`, business-day start, leap day, partial-period flags, `TO_DATE_ALIGNED` comparison, dense series, backdated documents.
- **Semantics:** ratios after sums (a region's margin is not the mean of its branches'), semi-additive balances, distinct counts, empty vs zero, mixed units never summed, division by zero, reversal pairs excluded.
- **Engine unit tests** with no Spring: formula parser and evaluator (property tests against `BigDecimal`), planner, merger, post-processors, every analyzer on a known fixture.
- **Registry lint test (`AnalyticsCatalogTest`):** every metric has a description, unit, domain, version and permission; derived formulas parse and reference existing metrics; every dimension a metric names exists; the generated catalog file is current.
- **Every pack method is tested with raw-SQL seeded fixtures** (CLAUDE.md applies the rule to `api/query`; packs get the same, because a fixture built by the code under test can agree with a bug).
- **Concurrency / load:** 8 callers doing quick sales while 4 run dashboards: sale p99 does not degrade beyond a stated margin; the semaphore sheds with `BUSY`.
- **Mutation checks** on the scope and sign rules (delete each guard -> a test goes red), as in plans 38.
- **Contract:** `OpenApiContractIT` table gains the read-POST rows; `ErrorCatalogTest`, `PermissionCatalogTest`, `ModuleBoundaryTest` updated and green.

## 13. How the owner verifies it by hand (per slice; S1 shown)

1. `make seed-analytics` loads the demo organization (never in the production profile).
2. Sign in as a user with `ANALYTICS.SALES_READ` + `PROFIT_READ` at the organization. `GET /api/v1/analytics/catalog?organizationId=$ORG` - the metric and dimension lists appear.
3. `POST /api/v1/analytics/query` with the example in section 8.2 - revenue, profit, margin by region by week with the year-ago comparison.
4. **Cross-check against the books with SQL**, no analytics code involved:
   `SELECT date_trunc('week', i.occurred_at AT TIME ZONE 'Asia/Dhaka') w, sum(l.line_total) FROM sales.sales_invoice i JOIN sales.sales_invoice_line l ON l.sales_invoice_id = i.id WHERE ... GROUP BY 1;` - and the ledger: the `SALES_REVENUE` account's credits less debits for the same weeks. The three agree to the cent; `DQ-001` shows 0.
5. Sign in as a branch manager (`SALES_READ` at one branch): the same query returns one branch, `meta.scope` says "1 of 5 locations", a request for profit answers `UNKNOWN_METRIC`.
6. `GET /api/v1/analytics/periods/resolve?preset=THIS_WEEK` shows Saturday-to-today in the organization's zone.

## 14. Risks

| Risk | Mitigation |
|---|---|
| Scope creep - this is a product, not a feature | Slices with stops; the catalogue's priorities; non-goals; R3 rows are not promised. |
| Wrong numbers are worse than none | Reconciliation as tests *and* as screen KPIs (DQ); one definition per metric; versions; caveats printed with every result. |
| A heavy dashboard slows counter sales (C11) | Dedicated pool, snapshot read-only transactions, timeout, concurrency limit, a load test in S10. |
| Live queries too slow at scale | Budgets stated; rollup tier designed and gated by measurement, not belief. |
| Sign errors on reversals (C6) | Prefer signed ledgers; explicit reversal handling in the sales pack with a property test; mutation checks. |
| Leaking a profit number to a clerk | Domain permissions, sensitivity classes, viewer-rights execution of shared objects, scope hash in the cache key, a parameterised scope test over every metric. |
| Definition drift as KPIs multiply | Registry lint test, generated catalog, versioned metrics, `metric_versions` stored on saved objects. |
| The layer matrix tempts a shortcut later | The inverted contract is the documented rule; `ModuleBoundaryTest` makes the shortcut a build failure. |
| Free-text districts and `kind` make geography dirty | Data-quality KPIs (DQ-010) expose it; a dropdown/normalisation is a master-data task, not an analytics hack. |
| Dependency on plan 41 for finance | S2-S5 deliver value without it; S6 waits; the engine labels gross-profit-only honestly meanwhile. |

## 15. Deviations to record in `PROGRESS.md` on approval

1. **Reporting, BI, budgets, financial statements and cost-centre reporting leave the deferred list** (spec sections 9 and 20, "Out of V1"; requirement audit "Deliberately out of V1"; CLAUDE.md "Do not expand scope"), by the owner's decision.
2. **A new module `analytics` and a new published contract package `platform/api/analytics`** (module map and layer matrix updated; nothing may access `analytics`).
3. **A new package kind** `internal/analytics` (metric packs) in guide section 1, and `analytics/internal/engine` as a framework-free core (guide section 1 allows a deviation when stated).
4. **A new permission family and error enum.**
5. **Derived tables in a new schema** (`analytics`), disposable and rebuildable.
6. **A read-only `POST` endpoint** (`/query`), added to the idempotency contract table as a safe read.
7. Possibly a **small caching dependency**, decided in the slice that adds it.
8. **Depends on the configuration platform** (plan 42) for every tunable value; the analytics module declares its settings there.

## 16. Decisions for the owner (each has a default; "go" accepts all)

| # | Decision | Default |
|---|---|---|
| D1 | Build the module as designed (inverted contract, live-first) | **yes** |
| D2 | Name `analytics`, URL prefix `/api/v1/analytics` | **yes** |
| D3 | "Region" = an org-unit depth the owner labels (not a type code) | **yes** |
| D4 | Week starts Saturday, weekend Friday, business day starts 00:00 (all configurable) | **yes** |
| D5 | Churn = no purchase in 2 x the customer's median interval (at least 30 days); dead stock 90 days; near-expiry buckets 3 / 7 / 14 / 30 days | **yes**, editable in settings |
| D6 | Profit visible only to `PROFIT_READ` holders (a branch manager can see revenue but not margin unless granted) | **yes** |
| D7 | All money documents (expenses, recurring costs, till sessions, transfers, budgets) live inside `accounting` (plan 41); analytics is the only new module | **decided by the owner, 2026-10-21** (plan 41, D-F1) |
| D8 | Returns / credit notes and discounts are scheduled after S3 (revenue is overstated until then; today there are none) | **yes**, own plan |
| D9 | Shared reports run with the viewer's rights | **yes** (not negotiable) |
| D10 | Alerts: in-app inbox first | **yes** |
| D11 | E-mail / SMS / push delivery | **later**, needs infrastructure the project does not have |
| D12 | Rollups: build only when a measured budget is missed (except the daily stock snapshot) | **yes** |
| D13 | The frontend session presents its structure and chart-library choice for review before coding (no chart library exists in `web/` today) | **yes** |
| D14 | Group view over several organizations: allowed now for a super admin by passing several ids; a proper platform-scoped group view waits for plan 39 | **yes** |
| D15 | Numbers in Bangladeshi digit grouping (lakh / crore) are a client formatting choice; the API returns plain decimals | **yes** |
| D16 | Roll-ups by the structure as it is today; historical (as-recorded) hierarchy only on request later | **yes** |
| D17 | Order of the first three slices: S0, S1, S2 (owner screen after about 10 days) | **yes** |
| D18 | Every report declares a date mode (day, range, as-of, fiscal, preset); pickers are built from the server's presets and bounds | **yes** |
| D19 | Custom dimensions from existing `jsonb` tags, declared in settings | **yes** |
| D20 | Build the configuration platform (plan 42) before analytics S0 | **yes** |
| D21 | PDF output: CSV / XLSX from the server first; PDF by the browser's print layout; a server-side PDF renderer only if the owner needs signed, archived PDFs | **yes** |

## 17. What the owner will see (illustrative figures; the screens belong to the frontend plan)

**Owner overview (one screen, top to bottom).** A period bar (today, this week, this month, this fiscal year, custom) with a comparison switch (previous period / last year / same weekday) and a place selector (whole company, a region, a branch). Tiles: *Revenue* (with a sparkline and the change), *Gross profit and margin*, *Net profit* (once plan 41 lands; until then the tile says "operating expenses are not recorded yet"), *Cash now*, *Receivables (overdue in red)*, *Payables (due this week)*, *Stock value (expiring within 7 days)*, *Orders due today / late*, *Active and new customers*. Below: *Branch league table* (revenue, margin, growth, rank, target attainment), *Top products / customers*, *What changed and why* (insights), *Alerts*, *Data health*. Every number opens the explorer on that metric with the same filters; every row opens the documents behind it.

**Explorer.** Pick metrics, dimensions, period, comparison, filters; see a chart and a table; save as a report; add to a dashboard; export. The same screen renders any KPI in the catalogue, so a new metric needs no new page.

**Branch / region comparison.** Choose KPIs and places; indexed to the company average; drill from region to branch to location.

**Cash and credit.** Cash by account and branch, receivables and payables aging, expected collections, cash forecast.

**Inventory and expiry.** Stock value and cover, below reorder point, overstock, dead stock, expiry buckets, losses by reason and place.

**Customers.** Active / new / lost, RFM segments, cohort retention, concentration, credit use, overdue, win-back list, standing-order adherence.

**Costs (after plan 41).** Daily and monthly expenses, fixed vs variable, by account tree and branch, break-even (budget vs actual later, with finance planning), profit bridge.
