# Plan 34 — the release follow-ups: find a document by number, base unit on every quantity, dependency scanning, load figures, quiet logs

Status: **instructed by the owner 2026-10-17** ("fix" against the "Should fix before or shortly after" list of the V1 release readiness entry, after plan 33). Written before the code as the project requires; the owner named the fixes, so it is built without a second approval step, slice by slice, with a stop after each for the human to look. Decisions that were mine to take are in §8 with their defaults.

> **Built 2026-10-17 - what differed from the plan while building (each measured, none changes the goal):**
> 1. **A** reuses the existing `SearchText` rule (trimmed, lower-cased, escaped, at most **100** characters, the same as every other `?q=`), not 30. Stock transfers already had `?q=`; the nine lists now match. `PurchaseOrderService.listFor` moved from two JPQL id-page queries to `DocumentKeyset` (like the other eight) so `q`, `supplierId` and `status` compose; the two repository queries were removed. A purchase order has no location, so any reader of purchasing at any place of the company still sees the company's orders (the existing rule) - the scope test says so.
> 2. **V19 exposed a real trap:** Flyway's PostgreSQL default holds a transaction open for its advisory lock, and `CREATE INDEX CONCURRENTLY` waits for every open transaction - including that one - so the first run hung for ten minutes. `spring.flyway.postgresql.transactional-lock: false` (commented in `application.yaml`) fixes it for every later concurrent-index migration too. Recorded in `docs/core/MIGRATIONS.md`.
> 3. **C** scans a CycloneDX SBOM of the resolved runtime dependencies, not `pom.xml`: scanning the pom resolved nothing (Spring Boot manages the versions) and reported a **false clean**, measured. The SBOM scan found **17 advisories (3 critical, 10 high) in 5 packages** - `tomcat-embed-core` 11.0.24, `jackson-core`/`jackson-databind` 2.21.5 and 3.1.5. Fixed in `pom.xml` by overriding the managed versions (Tomcat 11.0.25, Jackson 2.21.7 / 3.1.7); the scan is now clean, and demonstrably fails on the old Tomcat.
> 4. **D**: the baseline is in `docs/core/PERFORMANCE.md`. It found a tail-latency problem on quick sales under concurrency (not diagnosed - see there), which is a follow-up, not part of this plan.
> 5. **B** is the stock *list* views (balances and movements); the single-balance and single-movement API views carry no names and are unchanged.

**Goal:** close the five "should fix" items of the readiness review: F-009, F-010, dependency-vulnerability scanning in the core CI, a first measured load figure, and the log noise.

| # | Item | Size | Schema |
|---|---|---|---|
| A | **F-009** — `q` on the nine document lists, `customerId` on sales orders, `supplierId` on purchase orders | medium | **first forward-only migration** (`V19`, indexes only) |
| B | **F-010 step 1** — `baseUomId` / `baseUomCode` on every line view and on stock balance and movement views | medium | none |
| C | **Dependency scanning** in the core CI + Dependabot for Maven and Actions | small | none |
| D | **Load figures** — a repeatable, measured throughput/latency baseline of the real endpoints against real Postgres | small–medium | none |
| E | **Log noise** — the deprecated `@Valid` placements and Spring's generated password | small | none |

**Order:** E (smallest, clears the log so later runs read clean) → A → B → C → D. Each is its own commit.

## A. Find a document by number (F-009)

**Today (measured).** No document list takes a search. Lists are built by `DocumentKeyset` (`platform/api/jdbc`): a keyset page over one table with `Condition(sql, value)` filters, places and dates already composed (`DocumentKeyset.filters(...)`, `SalesOrderService.withPlaces`). Number columns: `order_no`, `delivery_no`, `invoice_no`, `receipt_no` (sales); `po_no`, `grn_no`, `invoice_no` + `supplier_invoice_no`, `payment_no`, `reference_no` (purchasing, direct purchase).

**Design.**
- One optional `q` on each of the nine lists: case-insensitive **substring** of the document number (a supplier invoice also matches the supplier's own invoice number). Substring, because a person on the phone says "0421", not "SINV-0421". Blank `q` = no filter. `q` is capped at 100 characters (`SearchText`) and bound as a parameter, never concatenated; `%`, `_` and `\` in it are escaped so they match themselves.
- One new `DocumentKeyset` helper, `contains(column, text)`, returning a `Condition` of the form `lower(<column>) LIKE ?` — written exactly as the index expression below, or the index is not used (the lesson of plan 19c).
- `customerId` on `GET /sales-orders`, `supplierId` on `GET /purchase-orders` (the other document lists already have the matching filter or its equivalent; measured per list while building and listed in the thread).
- **Index:** `V19__document_number_search_indexes.sql` — a trigram GIN index `USING gin (lower(<no>) gin_trgm_ops)` per searched column (`pg_trgm` already installed by V16). It is the first migration after launch, so it follows `docs/core/MIGRATIONS.md`: its own file, `CREATE INDEX CONCURRENTLY`, `-- flyway:executeInTransaction=false`. `MigrationFreezeTest` stays green because V19 is new and numbered after the baseline.
- Authorization unchanged: `q` only narrows what the caller could already list (permission and scope are applied by the same `places` conditions); a search can never reveal a document the list would not.

**Tests.** Per list (nine): a match by full number, by a middle fragment, in other case; no match returns an empty page; `q` combined with a place filter and with a status/date filter; a `q` of `%` or `_` matches nothing it should not; a document the caller's scope does not cover is not returned even when its number matches (test 6 family); cursor paging with `q` set (second page is the continuation, not a repeat). `EXPLAIN` check (one test, not per list): the sales-order search uses the trigram index on a table of enough rows. Mutation checks: drop the `lower(...)`; drop the escape; drop the `places` condition from the search path; ignore `q`.

## B. The unit a quantity is in (F-010, step 1)

**Today (measured).** Line quantities are in the product's **base** unit; `uomId` / `uomCode` on a line is the unit it was **entered** in. Only sales-order lines also carry `enteredQuantity` / `enteredUnitPrice`. A purchase-order, goods-receipt, direct-purchase or delivery line therefore cannot label its quantity from the line alone ("2 cartons" read as "24 CTN").

**Design (no schema change).** Add `baseUomId` and `baseUomCode` to the line responses that have a `uomCode` today — sales-order line, delivery line, purchase-order line, goods-receipt line, direct-purchase line — and to `StockBalanceView` / `StockMovementView` (and their list rows). Both label helpers (`PurchasingLabels`, `SalesLabels`) already batch their lookups per page; they gain one batched `ProductQuery.baseUomsOf(productIds)` (already published, plan 30) and resolve the base unit codes in the same `UomQuery.summariesOf` call, so a page costs one extra query, not one per row. Inventory resolves the same way through the published catalog queries.

**Not in this step (needs an owner decision and a migration):** step 2 of F-010 — storing `enteredQuantity` / `enteredUnitCost` on purchase and direct-purchase lines like sales-order lines. It needs a forward-only migration with a best-effort backfill of history. Left in F-010 as the remaining half; the base unit already makes every quantity correctly labelled.

**Tests.** A product bought in cartons (factor 12): each of the five documents returns `quantity` in base, `uomCode = CTN`, `baseUomCode = PCS`; a product with no alternative unit returns the same code twice; stock balance and movement carry the base code; a page of 50 lines costs a bounded number of statements (statement count assertion, not per row). Mutation checks: return the entered unit as the base; skip the batch (per-row lookup — the statement-count test must fail).

## C. Dependency scanning in the core CI

The web job already runs `pnpm audit:check`. For core: (1) `.github/dependabot.yml` — weekly Maven updates for `/core` and GitHub Actions updates, grouped so the solo developer gets few PRs; (2) a `dependency-scan` job in `core.yml` that scans `core/pom.xml` and fails on **HIGH and CRITICAL** with a fixed version available (the same bar as the web). It runs in parallel with `verify`, needs no secret, and does not block the image publish when the vulnerability database itself is unreachable (it reports, it does not guess). **Verified by:** running the same scanner locally against the current `pom.xml` and recording its findings in PROGRESS (anything it finds is fixed or written down with a reason).

## D. Load figures

No figure exists today. The aim is not a benchmark for its own sake but one number the owner can reason with: "this single instance, on this database, serves N of the real operations per second at p95 under X ms". A repeatable script under `core/loadtest/` (a small k6 or JDK `HttpClient` runner, whichever needs nothing installed — decided in the slice) against a **throw-away** stack started by its own command (own ports, own database container — the owner's backend and demo are never touched), driving four real paths: login, a list page, a quick sale (the heaviest write: stock lock, period lock, entry sequence, three documents), and a stock availability read; at 1, 8 and 32 concurrent callers for a fixed duration. Output goes to `docs/core/PERFORMANCE.md` with the hardware, the data size and the date, and with the limit named: one run on a developer machine is an order of magnitude, not a promise.

## E. Log noise

Two sources named by the review: the deprecated `@Valid` placements (12) and Spring Security's "Using generated security password" line (the application has its own authentication, so the auto-configured in-memory user is dead weight and a line that makes a reader look for a default password that does not exist). Fix each at its source — move the `@Valid`/constraint to the supported position; define the application's own `UserDetailsService` bean so the auto-configuration backs off (or exclude it) — and confirm by starting the application in a test and asserting the captured log has neither line. No change to behaviour.

## Out of scope (this plan)

F-010 step 2; MFA / service accounts / approval limits (the hardening plan); a backup/restore procedure and the owner's hand-checks (still open before real money); full-text search (the trigram substring is the design); a load-test in CI.

## Files (by path), main ones

A: `platform/api/jdbc/DocumentKeyset.java` (+`contains`), the nine services' `list` methods and nine controllers, `db/migration/V19__document_number_search_indexes.sql`, tests per list + `DocumentSearchIT`. B: `PurchasingLabels`, `SalesLabels`, five line responses and their construct sites, `inventory/api/view/StockBalanceView`, `StockMovementView`. C: `.github/dependabot.yml`, `.github/workflows/core.yml`. D: `core/loadtest/*`, `docs/core/PERFORMANCE.md`. E: the offending `@Valid` sites; a security configuration bean. Docs: PROGRESS, threads F-009 / F-010 (answered) and one new CONTRACT thread (B-014) for the web, BOARD.

## Decisions taken (defaults)

1. Substring (not prefix) search, 30 characters at most, trigram index. 2. `V19` is the first forward-only migration; indexes only, `CONCURRENTLY`. 3. F-010 is split: base unit now, entered values later. 4. The scan blocks the merge on HIGH/CRITICAL with a fix available. 5. The load run uses its own throw-away stack and never touches the owner's.
