> **SUPERSEDED IN PART** — this Phase 1 audit was written before requirements were clarified.
> Three of its assumptions are wrong: it assumes SaaS multi-tenancy (actual: single-tenant per
> deployment), a 2-3 person team (actual: solo, ~1 month), and undecided currency (actual: BDT only).
> Read `02-architecture-specification.md` instead; it supersedes this document wherever they conflict.
> Retained for the reasoning in §4, which still stands.

# Oakebase — Phase 1: Requirement & Architecture Audit

Status: draft for review
Date: 2026-08-26
Scope: audit only. No implementation design ratified, no code.

---

## 0. Verdict up front

The brief is technically literate and mostly correct in its principles. It is wrong in three places that matter, and it is dangerously silent in one.

| | |
|---|---|
| **Wrong 1** | Microservice extraction is over-weighted as a design goal. For a mid-size ERP the correct terminal state is a modular monolith, permanently, plus one or two extracted read/integration services. Designing V1 around extraction buys an option you should probably never exercise. |
| **Wrong 2** | Event-driven-by-default between modules will produce incorrect ERP behaviour. Stock reservation, ledger posting and document numbering are invariants, not side effects. Async them and you oversell inventory and unbalance the books. |
| **Wrong 3** | The roadmap puts Accounting at Phase 7. Build the documents first and the ledger last and every posting gets retrofitted, incompletely. The ledger must exist before the first document that posts to it. |
| **Silent on** | Multi-tenancy model. The brief says "consider future multi-tenancy even if not implemented in V1." Tenancy is not a feature that gets added; it is a property of every table and every query. This decision cannot be deferred; it is load-bearing for every table, every query and every security boundary. |

And the largest risk on this project is not architectural. A perfect architecture that stalls at Phase 3 is worth less than a good-enough one that reaches a paying user. The scope section below is therefore aggressive on purpose.

---

## 1. Audited current state

Facts, from the working tree, not from the brief.

```
tracked files          9
java source files      1   (OakebaseApplication.java)
resources              1   (application.yaml)
migrations             0
tests                  0
```

**Stack in place**

| Item | Value | Assessment |
|---|---|---|
| Spring Boot | 4.1.1 | Current. See risk R-6 on ecosystem lag. |
| Java | 25 | LTS. Fine. Confirm build + deploy toolchain both on 25. |
| Package root | `com.oakebase` | Consistent throughout. Good. |
| PostgreSQL | 18 (compose) | Correct choice. RLS, partitioning, `SELECT FOR UPDATE`, `jsonb` all needed later. |
| Flyway | core + postgresql, `locations: classpath:db/migration` | Correct. Directory does not exist yet. |
| `ddl-auto` | `validate` | Correct. Never relax this. |
| `open-in-view` | `false` | Correct. Keep. |
| Actuator exposure | `health,info` only | Correct. |
| Error responses | `include-message: never`, `include-stacktrace: never` | Correct default, but means you MUST build a deliberate error model (§4.9) or clients get opaque 500s. |
| Testcontainers | 1.20.6 | Behind current. Bump when adding the first integration test. |
| Redis | in compose, no dependency in `pom.xml` | Correct restraint. A caching layer built before a profiler says where the cost is becomes dead weight. Leave it uncabled until a measured hotspot exists. |
| `.env` | committed to working tree, ignored by git | Verify `.gitignore` covers it and that no secret ever reached history. |

**Judgement:** the foundation is clean and the obvious past mistakes have already been corrected. Nothing here needs undoing. This is a good place to start from.

---

## 3. Requirement audit

### 3.1 Assumptions I am making

If any of these is wrong, tell me — several change the design materially.

| # | Assumption | Impact if wrong |
|---|---|---|
| A1 | Small team (1–3 engineers), no dedicated SRE/DBA | Complexity budget. Drives almost every "no" in §4. |
| A2 | No production users today; no data migration burden | If there are existing users, migration and compatibility become Phase 0 concerns |
| A3 | Web/API backend only; UI is a separate concern | If a POS/offline client is required, see Q-5 — that is a major architectural fork |
| A4 | Single currency per organization in V1 | Multi-currency is not retrofittable into a ledger cheaply. See Q-4. |
| A5 | Deployment is a container on a VM or small k8s; not per-customer on-prem installs | Per-customer on-prem inverts the tenancy decision (§4.4) |
| A6 | "Millions of transactions" means lifetime volume, not per-day | Per-day millions changes partitioning, read-model and hardware planning |

### 3.2 Contradictions in the brief

| # | Contradiction | Resolution |
|---|---|---|
| C1 | "Build a small but architecturally excellent V1" vs a V1 module list of 11 modules including Accounting, Purchasing, Sales and Production | Cut the module list. §6 proposes the cut. |
| C2 | "Modular first, distributed later" vs "for every major module define produced/consumed events, extraction strategy, public interfaces" as a V1 deliverable | Define ownership and public API per module. Do not write speculative extraction plans for modules that do not exist. Extraction strategy is one document, written once, not eleven. |
| C3 | "Do not create abstractions until they solve a real architectural problem" vs a prescribed 4-layer package structure for all 11 modules | Grade the structure by module complexity. §4.10. |
| C4 | "Do not introduce technology because it is popular" vs an evaluation list containing Kafka, gRPC, Redis, k8s, OpenTelemetry | Applied honestly, that principle rejects Kafka, gRPC and Redis for V1. §4.3. |
| C5 | Customer and Supplier as separate modules, each owning balances, while Accounting owns AR/AP | Two sources of truth for the same money. Resolve via §4.7. |
| C6 | "Workflows should be configurable where appropriate" vs a minimal V1 | A configurable workflow engine is a product in itself. V1 gets fixed document states with optional steps skippable by configuration flag, not a rules engine. |

### 3.3 Missing requirements — blocking

These cannot be designed around. Answers needed before Phase 2 (domain analysis).

| # | Question | Why it is load-bearing |
|---|---|---|
| Q-1 | **Tenancy model:** one deployment serving many customer companies (SaaS), or one deployment per customer? | Determines schema shape of every table, the security model, the backup/restore story, and whether RLS is mandatory |
| Q-2 | **Complexity budget:** team size and target date for first real user | Determines how much of §4 is affordable. A 1-person team and a 12-module V1 does not converge. |
| Q-3 | **First concrete customer/vertical.** Is there one? (History suggests a dairy/`kf` origin.) | A generalized ERP validated against zero real businesses is a configurable nothing. Generality is *extracted* from two real implementations, never *designed* before the first. |
| Q-4 | **Jurisdiction:** country, tax regime (VAT/GST/none), fiscal year convention, currency, multi-currency required? | Tax and ledger structure are not retrofittable. Gapless statutory document numbering (§4.11) is a legal requirement in some regimes and a concurrency bottleneck. |
| Q-5 | **Is POS / offline operation in scope?** "Retail" in the target list implies it | Offline-tolerant clients force client-generated IDs, sync/conflict resolution, and a fundamentally different write path. Architectural fork. |

### 3.4 Missing requirements — non-blocking but must be captured

Unit-of-measure conversion rules · pricing and discount precedence · tax calculation precedence (line vs document, inclusive vs exclusive) · money rounding policy and scale · credit-limit enforcement point (order vs delivery vs invoice) · negative stock allowed? · backorder handling · returns/credit notes (inbound and outbound) · landed cost on purchases · attachment/document storage · report consumers and latency tolerance · audit-log retention · integrations (payment gateway, e-invoicing, bank, shipping) · SLA/RTO/RPO.

Returns and credit notes deserve a specific flag: they are routinely omitted from V1 and they invert both the stock ledger and the accounting ledger. Design the ledgers to accept signed movements from day one so returns are data, not a new feature.

---

## 4. Challenges to the brief

Each: what was asked → the problem → the recommendation.

### 4.1 Microservice extraction is the wrong optimization target

**Asked:** design V1 so every module can become a service; define an extraction strategy per module.

**Problem:** ERP's core write path is transactionally coupled by nature. Confirming a sales order reserves stock and, on invoicing, posts to the ledger. In one process that is one ACID transaction. Split across services it becomes a saga with compensating actions, and "compensating" a posted ledger entry is a reversing journal that an accountant has to explain. You would be paying permanent complexity to solve a scaling problem that a mid-size ERP does not have: this workload is tens of writes per second at the high end, which a single Postgres instance handles without noticing.

Extraction also rarely fails for the reason people prepare for. It fails on data ownership and on shared reference data, not on package structure.

**Recommendation:** Adopt *extractability as a cheap by-product*, not a goal.
- Do the things that are free and independently valuable: no cross-module foreign keys, no cross-module table reads, explicit module public APIs, events for side effects, module-scoped schemas.
- Do **not** do the things that cost now: no gRPC, no message broker, no service discovery, no per-module deployment artifacts, no speculative per-module extraction documents.
- State the expected terminal architecture honestly: **modular monolith, indefinitely.** The realistic extraction candidates are a reporting/read-model service and an integrations gateway — both of which are read-mostly and genuinely decoupled. Sales, Inventory and Accounting should be expected to stay together for the life of the product.

Progressive path if it is ever needed: one schema per module in one database → separate databases → separate processes. Enforcing module-owned schemas in V1 costs nothing and makes step one already done.

### 4.2 Async-by-default between modules is incorrect for ERP invariants

**Asked:** prefer events over direct calls; `Sales Order Confirmed → Inventory → Accounting → Notification`.

**Problem:** if inventory reservation happens asynchronously after order confirmation, two concurrent orders for the last unit both confirm. You have sold stock you do not have, and the failure surfaces minutes later in a consumer, where there is no user to tell. The same argument applies to credit-limit checks and to ledger balance validation.

**Recommendation:** classify by whether the interaction protects an invariant.

| Interaction | Mode | Reason |
|---|---|---|
| Sales order confirm → stock reservation | **Synchronous**, same transaction, via Inventory's published API | Overselling is an invariant violation, must fail the command |
| Sales order confirm → credit limit check | **Synchronous**, read | Must be able to reject the command |
| Delivery confirmed → stock issue (ledger movement) | **Synchronous**, same transaction | Stock ledger and delivery document must agree or neither exists |
| Invoice posted → journal entry | **Synchronous in V1**, same transaction | Guarantees `Double-entry not enforced` cannot recur. Revisit only if posting becomes a measured bottleneck. |
| Anything → audit log | Async, durable | Side effect |
| Anything → notification, email | Async, durable | Side effect, failure is tolerable |
| Anything → read models / reporting projections | Async, durable | Eventually consistent by definition |
| Anything → external integration | Async, durable, retryable | Third party is unreliable |

The rule to write into governance: **an event may not be the mechanism by which an invariant is maintained.** Events carry facts about the past; they do not enforce rules about the present.

Note that "synchronous" here means a direct call to another module's *published application API*, not to its internals or its repositories. Coupling to a stable in-process contract is normal and good. The prohibition is on coupling to another module's tables and internal classes.

### 4.3 Infrastructure the brief lists that V1 should reject

| Technology | V1 verdict | Reason | Admission criterion |
|---|---|---|---|
| Kafka | **No** | Single deployable, zero external consumers, no replay requirement. A Postgres-backed outbox with a polling publisher provides ordering, durability and idempotency at a fraction of the operational cost. | A second deployable, or an external consumer needing replay |
| gRPC | **No** | No service-to-service traffic exists | First extracted service |
| Redis | **No** | No measured hotspot, and caching built speculatively is maintenance without benefit. | A profiled read that a Postgres index cannot fix, or a need for distributed rate-limit/session state across instances |
| Kubernetes | **Not required** | Compose for local, container on a host for production. Keep the app 12-factor so k8s stays a deployment detail. | Multi-instance scaling or HA requirement |
| OpenTelemetry | **Yes** | Cheap, and retrofitting correlation IDs is painful. Traces + structured JSON logs + Micrometer metrics from Phase 0. | — |
| Flyway | **Yes**, already present | Non-negotiable | — |
| Testcontainers | **Yes**, already present | Every DB test against real Postgres. Behaviour under RLS and locking cannot be tested on H2. | — |
| ArchUnit / Spring Modulith verification | **Yes** | This is the enforcement layer that §2 says the project structurally needs | — |

**Positive recommendation — Spring Modulith.** It exists to solve exactly the problem this brief describes, and it replaces several bespoke pieces the brief implies building:

- module boundary verification as a test (ArchUnit-backed) — enforces governance Rules 1, 2, 4
- explicit named interfaces: a package is a module's public API, everything else is internal and the test fails if another module imports it — enforces "modules communicate through explicit contracts"
- the Event Publication Registry: durable, transactional event publication backed by a JDBC table with republish-on-restart. **This is the transactional outbox, already implemented, no Kafka required.**
- generated module documentation and dependency diagrams — the module dependency matrix the brief asks for, generated from code rather than maintained by hand and going stale

Verify the Modulith version aligned with Boot 4 via its BOM before committing to it. If it is not yet Boot-4-ready, fall back to plain ArchUnit rules plus a hand-rolled outbox table; the architecture does not change, only the amount of code you write.

### 4.4 Multi-tenancy — decide now, and enforce it in the database

**Asked:** "consider future multi-tenancy even if true SaaS multi-tenancy is not implemented in V1."

**Problem:** tenancy is not a feature you add; it is a property of every table and every query. Retrofitting it means touching every row, every index, every repository and every test.

Also, a vocabulary error to fix before modelling: the brief and the previous code conflate three distinct things.

- **Tenant** — the isolation boundary. Who is billed, whose data must never mix.
- **Organization** — a legal entity that owns a chart of accounts and a fiscal calendar. A tenant may have several.
- **Branch** — an operational unit within an organization. Scopes documents and users.
- **Warehouse** — a stock location, belonging to a branch.

Getting this hierarchy wrong is expensive because the accounting boundary sits at Organization, the security boundary at Tenant, and the operational boundary at Branch. The previous code had `tenant` and `branch` as sibling modules with no clear relationship.

**Recommendation (assuming SaaS — pending Q-1):** shared schema, `tenant_id` on every tenant-owned table, isolation enforced by **PostgreSQL Row-Level Security**, with the tenant set on the connection inside the transaction (`SET LOCAL app.tenant_id`) by a single interceptor tied to the transaction lifecycle, never by a `ThreadLocal` the application sets and hopes to clear.

Why RLS as primary rather than application filtering: application filtering is correct until the day someone writes one query without the predicate, and that day is invisible until it is a breach. RLS makes the omission fail closed. Application-level scoping still exists, but as defence in depth and for query performance, not as the security boundary.

Costs to accept, openly: RLS interacts with connection pooling (must be `SET LOCAL`, inside the transaction, so the pool cannot leak it); it applies to the application role only, so migrations and admin jobs run as a bypass role; and every tenant-scoped index must lead with `tenant_id`. All three are manageable and all three must be tested, with the isolation test written before the second tenant exists.

If Q-1 answers "one deployment per customer", nearly all of this disappears — you still carry `organization_id` for multi-entity customers, but RLS becomes optional. That is why Q-1 is blocking.

### 4.5 Accounting must be built early, not last

**Asked:** Accounting at roadmap Phase 7; "determine whether full double-entry should be in V1."

**Problem:** documents that exist before the ledger get their postings retrofitted, and retrofitted postings are always incomplete — which is exactly the previous outcome. Every invoice, payment, receipt, stock adjustment and inventory revaluation created before the ledger exists is a hole someone has to backfill by hand.

**Recommendation:**

- **Full double-entry, in V1, non-negotiable.** There is no such thing as a cheap simplified ledger that upgrades later. A partial ledger is not 60% of an accounting system; it is 0% of one plus a migration.
- Its own bounded context, owning: Chart of Accounts, Fiscal Period, Journal, Journal Entry, Journal Line, and the AR/AP subledgers.
- **Journal entries are append-only.** No update, no delete, no soft delete. Corrections are reversing entries. Enforce with a DB trigger or a revoked UPDATE/DELETE grant, not with a code comment.
- Every entry balances to zero; enforce in the aggregate *and* with a deferred DB constraint.
- Posting to a closed fiscal period is rejected by the domain.
- The ledger core lands **with the first posting document** (purchasing, §6), not after all documents exist.
- Out of V1 scope: financial statement generation, multi-currency revaluation, tax engines, cost centres, budgets, consolidation. The ledger's *shape* must not preclude them; its *features* need not include them.

### 4.6 Inventory — ledger is truth, balance is a derived row

**Asked:** "explain the correct source of truth for inventory."

**Recommendation:**

- The **stock ledger** (append-only, signed movements: `+` receipt, `−` issue, transfers as a pair) is the sole source of truth. Every movement references its source document. No movement exists without a document; no document changes stock without a movement.
- `stock_on_hand (tenant, warehouse, product, [batch]) → quantity, reserved, version` is a **derived balance row**, maintained in the same transaction as the movement, carrying `@Version` for optimistic locking, or updated under `SELECT ... FOR UPDATE` for high-contention SKUs. It must be reconstructible by replaying the ledger — write that reconciliation job in V1 and run it in CI against generated data. It is the test that proves the invariant.
- **Reservation is separate from on-hand.** Available = on_hand − reserved. Sales orders reserve; deliveries convert reservation into an issue movement. Without this, confirmed orders and physical stock diverge.
- **Valuation method must be chosen in V1** because it determines the ledger's shape. FIFO requires cost layers (a second append-only structure with consumption tracking); moving weighted average requires only a running cost on the balance row. Recommendation: **moving weighted average** unless a target customer or jurisdiction requires FIFO. A `ValuationMethod` enum with one implemented branch is the classic sign of an unmade decision encoded as a configuration option.
- **Batch/lot, serial numbers, expiry, bin locations:** decide inclusion in V1 deliberately, because batch changes the ledger's grain. Recommendation: include `batch_id` as a **nullable column on the ledger and balance grain from day one**, but ship the batch *features* (expiry rules, FEFO picking) later. Adding a column to the grain later is a migration of every stock row; leaving it nullable is free.
- Negative stock: decide per-warehouse policy, default deny.

### 4.7 Customer and Supplier are one context, and neither owns balances

**Asked:** separate Customer and Supplier modules, each holding balances and credit limits.

**Problem:** two issues. First, the same legal entity is frequently both — you buy from and sell to the same company — and duplicated master data means duplicated addresses, duplicated tax IDs, and two names for one party in reports. Second, and worse, `customer.balance` is accounts receivable, which the ledger already owns. Two writable sources of truth for the same money is the defect class that generates "the ERP says one thing and the accounts say another."

**Recommendation:**

- One **Partner** context owning party master data: identity, tax registration, addresses, contacts, groups, and the roles it plays (`CUSTOMER`, `SUPPLIER`, or both). Terms specific to a role (payment terms, price list, credit limit *policy*) hang off the role.
- **Balances live in Accounting**, in the AR/AP subledgers. Anything the Partner module or a UI shows as "customer balance" is a read model projected from the ledger, explicitly read-only.
- Credit limit: the *limit* is partner policy; the *exposure* is a ledger query. The check is a synchronous read at the enforcement point chosen in §3.4.

Same rule generalized, and it is the single most useful data-ownership rule in the whole document: **a balance is never a stored field on a master-data entity.** `product.quantity`, `customer.balance`, `supplier.balance` are all the same mistake. Master data owns identity and policy. Ledgers own quantities and money.

### 4.8 Immutability and soft delete

Classify every aggregate into one of three, and record the choice in the module's documentation:

| Class | Rule | Examples |
|---|---|---|
| **Append-only** | No UPDATE, no DELETE, at the DB grant level. Corrections are new opposing records. | Journal entries, stock movements, payments, audit log, outbox |
| **State-machine documents** | Mutable only through explicit state transitions; terminal states are frozen; every transition audited | Sales order, purchase order, delivery, invoice, receipt |
| **Master data** | Editable, versioned by `@Version`, soft-deletable via a status/`archived_at`, never hard-deleted once referenced by a document | Product, partner, warehouse, user, chart of accounts |

Applying one deletion policy to every table is how "soft delete" ends up documented but unenforced. If soft delete is used, it must be enforced by a mechanism — a filtered view, a repository base type, or an RLS-style predicate — not by remembering to add `where deleted = false`.

### 4.9 Error model and API contract

`include-message: never` is set, which is correct, and which means an explicit error contract is mandatory or every failure is an opaque 500.

- One error response shape: stable machine-readable `code`, human `message`, `correlationId`, `timestamp`, optional `details[]` for field-level validation errors. Codes are part of the API contract and never change meaning.
- One exception hierarchy, mapped centrally. The previous `Duplicate exception types` finding came from having none.
- Domain exceptions carry a code and no HTTP knowledge. The mapping to HTTP status lives in the web layer only.
- `Idempotency-Key` required on every state-changing endpoint, stored per `(tenant, endpoint, key)` with the response snapshot, replayed on repeat. This is the structural fix for duplicate payments and duplicate orders — a server-side guarantee, not a client-side concern.
- Correlation ID accepted from the caller or generated, propagated to logs, traces, events and the audit log.
- Cursor-based pagination for anything that can grow unbounded; offset pagination degrades and invites deep-page scans.
- API versioning: URI-prefixed `/api/v1`. Decide the deprecation policy once, now, while there are zero clients.
- Never expose entities. Records as DTOs, explicitly mapped.

### 4.10 Package structure — grade it, and note the reserved word

**Asked:** `domain/ application/ infrastructure/ interface/` inside each of 11 modules.

Two problems.

**`interface` is a Java reserved word and cannot be a package name.** Use `api/` or `web/`. Minor, but it means the proposed tree has never been compiled.

**Uniform four-layer structure applied to trivial modules is ceremony.** A unit-of-measure lookup does not need a domain service, a repository port, an adapter and a mapper. Applying the full structure everywhere is precisely the "abstraction that does not solve a real architectural problem" the brief forbids elsewhere.

**Recommendation — two tiers.**

*Core modules* (inventory, accounting, sales, purchasing) — genuine domain complexity, invariants, state machines. Full separation:

```
inventory/
├── InventoryModule.java        module descriptor / named interface marker
├── api/                        PUBLISHED to other modules: commands, queries, DTOs, events
├── domain/                     pure Java. no Spring, no JPA, no jakarta.persistence
│   ├── model/                  aggregates, entities, value objects
│   ├── event/                  domain events
│   └── service/                domain services
├── application/                use cases. one class per command. transaction boundary lives here.
├── infrastructure/             JPA entities + mappers, repository impls, config
└── web/                        controllers, request/response records
```

*Supporting modules* (catalog, partner, organization, identity) — mostly master data:

```
catalog/
├── api/                        published contracts
└── internal/                   everything else, JPA-annotated aggregates, services, controllers
```

Promote a module from tier 2 to tier 1 when it earns it. Demoting is easy; the reverse is the expensive direction, so the tier-1 list should be short and evidence-based.

The `domain/` package in tier-1 modules being framework-free is the rule worth enforcing mechanically: an architecture test asserting `domain` imports nothing from `org.springframework` or `jakarta.persistence` is one line and it is what makes "business rules testable without infrastructure" true rather than aspirational. It does imply separate JPA persistence models and mapping for those four modules. That cost is real; it is worth paying in exactly those four and nowhere else.

### 4.11 Concurrency — answers, not principles

The brief asks "what happens if two users do this simultaneously" for every critical operation. The four that matter:

| Operation | Race | Mechanism |
|---|---|---|
| Two deliveries issue the last unit | Both read on-hand 1, both write 0 | `@Version` on the balance row; loser retries. High-contention SKUs escalate to `SELECT ... FOR UPDATE` on the balance row, ordered by product id to avoid deadlock |
| Two payments applied to one invoice | Double-settlement | `Idempotency-Key` at the API, plus `@Version` on the invoice, plus ledger append-only so the second write cannot silently overwrite |
| Two documents take the same number | Duplicate invoice number — often a legal problem | Per `(tenant, series, period)` counter row with `SELECT ... FOR UPDATE` inside the transaction. **This serializes document creation within a series.** If the jurisdiction (Q-4) permits gaps, use a Postgres sequence instead and get concurrency back. Decide explicitly; do not discover it in production. |
| Concurrent journal posting into a period being closed | Entry lands in a closed period | Period status checked and locked within the posting transaction |

Isolation level: `READ COMMITTED` (Postgres default) plus explicit locking, rather than `SERIALIZABLE` globally. `SERIALIZABLE` moves the problem to serialization failures under load and needs retry handling anyway. Where retries are used, they must be at the command boundary, and the command must be idempotent for the retry to be safe — which it is, given the `Idempotency-Key` design.

### 4.12 RBAC — permissions plus scope, no policy engine

`RESOURCE.ACTION` permissions as the brief proposes are correct. The scope dimension is where it usually goes wrong.

- Permission grants the *verb*: `INVENTORY.ADJUST`.
- A separate **scope assignment** grants the *where*: user X holds role R at organization O, branch B, warehouse W.
- Authorization = does the user hold the permission, **and** does the target entity fall within an assigned scope. Both checks, always. A permission without a scope check is a cross-branch data leak.
- Enforce at the **application service** boundary, not the controller. Controllers are one of several entry points; jobs and event handlers are others.
- Scope is also a query concern: list endpoints filter by assigned scope, with RLS as the backstop.
- Skip in V1: role hierarchy/inheritance (compose permission sets instead — inheritance produces "why can this user do that" incidents), dynamic policy engines, per-record ACLs.
- The isolation test suite must include the explicit negative: user of tenant A, authenticated, cannot read tenant B by direct id.

### 4.13 Audit

Two distinct mechanisms, frequently conflated:

1. **Audit fields** on every table: `created_at/by`, `updated_at/by`, `version`. Cheap, automatic via JPA auditing.
2. **Audit log** for business-significant actions: who, what, when, where (tenant/org/branch), before, after, correlation ID, and the reason where the domain requires one (stock adjustments and journal reversals should require a reason). Append-only, written asynchronously via the durable event mechanism, never in the request's critical path.

Ledger tables are not audited by mechanism 2 — they *are* the audit, being append-only by construction.

---

## 5. Principles from the brief that survive unchanged

Stated so it is clear what is being kept: modular monolith for V1; DDD applied to boundaries rather than folder names; framework-free domain in core modules; SOLID without abstraction for its own sake; module-first packaging; database reinforcing module boundaries; no `ddl-auto` in production; architecture tests enforcing boundaries; security designed in; observability from the start; module-owned data; stable contracts; "modular first, distributed later."

That is most of the brief. The disagreements in §4 are about sequencing and about which options are worth paying for now — not about the fundamentals, which are sound.

---

## 6. Recommended V1 scope

The brief's roadmap is 10 phases covering 11 modules. Under assumption A1 that is multi-year, and history says a multi-year plan on this project gets deleted at month nine. Proposed cut, with the reasoning made explicit so it can be argued with.

**In V1**

| Phase | Content | Why here |
|---|---|---|
| **0 — Foundation** | Module skeleton + boundary verification; Flyway baseline; tenant/RLS mechanism + isolation test; error model; idempotency; auth; observability; CI with architecture tests; Testcontainers harness | Every one of these is retrofit-expensive and all of them are cheap now |
| **1 — Identity, Organization, RBAC** | Users, roles, permissions, scope assignment; tenant → organization → branch → warehouse | Everything else depends on scope existing |
| **2 — Catalog + Partner** | Products, categories, UoM, tax config, pricing basics; partners with customer/supplier roles | Master data for everything downstream |
| **3 — Inventory + Warehouse + Accounting core** | Stock ledger, balances, reservations, adjustments, transfers, valuation. Chart of accounts, fiscal periods, journal, posting engine, AR/AP subledgers | The two ledgers are the heart of the system. Built together so the first document posts to both. This is the change from the brief's roadmap. |
| **4 — Purchasing** | Purchase order → goods receipt → supplier invoice → payment. Requisition/approval optional and configurable off | Inbound flow. Proves stock increase + AP posting end to end. Simpler than sales because there is no reservation. |
| **5 — Sales** | Sales order → delivery → invoice → receipt. Quotation optional | Outbound flow. Proves reservation, availability, credit limits, AR posting. |

That is the smallest thing that is a real ERP: you can buy stock, hold it, sell it, and the books are correct.

**Deliberately out of V1:** Production/BOM/work orders · quotations and purchase requisitions as mandatory steps · configurable workflow engine · multi-currency · reporting and BI · external integrations · advanced batch/expiry/FEFO features (though the column stays, §4.6) · serial number tracking · landed cost · bin-level locations · cost centres · budgets.

Production is correctly identified in the brief as a later module. The architectural requirement it imposes is only that it can post stock movements through Inventory's published API without Inventory knowing what production is — which the §4.6 design already satisfies, since a work order is just another source document for signed movements.

---

## 7. Risk register

| # | Risk | Severity | Mitigation |
|---|---|---|---|
| R-1 | **Not shipping.** Architectural completeness competing with delivery. | **Critical** | Timebox Phase 0. Ship Phase 3 to one real user before building Phase 4. Every architecture decision gets a cost justification or it does not happen. |
| R-2 | **Generalization without a reference customer.** Building for eight verticals, validated by none, competing with mature free ERPs. | **Critical** | Answer Q-3. Build the core generic, validate against one real business, extract generality from the second — never before. |
| R-3 | **Tenant isolation defect.** | **Critical** | RLS as primary boundary (§4.4). Negative isolation tests in CI from Phase 0. |
| R-4 | **Accounting correctness.** | **High** | Ledger before documents; append-only enforced at DB grant level; balanced-entry constraint. |
| R-5 | **Scope inflation.** 11 modules, 38 deliverables, small team. | **High** | §6 cut. New module requires stated owner, data ownership, and a named user need. |
| R-6 | **Boot 4 / Java 25 ecosystem lag.** MapStruct, ArchUnit, Spring Modulith, Springdoc may trail. | **Medium** | Spike each dependency in Phase 0 before it is load-bearing. Fallbacks exist for all of them. |
| R-7 | **Framework-free domain increases boilerplate** (separate persistence models + mapping in 4 modules). | **Medium** | Confined to tier-1 modules only (§4.10). Reassess after Phase 3 with real numbers. |
| R-8 | **Gapless document numbering serializes writes.** | **Medium** | Depends on Q-4. Prefer sequences if gaps are legally permitted. |
| R-9 | **Documentation drift.** Hand-maintained architecture docs go stale and then get deleted. | **Medium** | Generate module docs from code (Modulith). ADRs are dated, immutable and short. This document is superseded by ADRs, not by more prose. |

R-1 and R-2 are the ones that actually decide whether this project exists in a year. R-3 through R-9 are engineering problems with known solutions.

---

## 8. Decisions required before Phase 2

Blocking on Q-1 through Q-5 in §3.3. In parallel, the following ADRs should be opened, since design work stalls on them:

| ADR | Decision |
|---|---|
| 001 | Modular monolith; terminal architecture; extraction limited to reporting and integrations |
| 002 | Tenancy model and isolation mechanism |
| 003 | Tenant / organization / branch / warehouse hierarchy and semantics |
| 004 | Sync vs async classification rule for inter-module interaction |
| 005 | Durable event mechanism (Modulith event publication registry vs hand-rolled outbox); no broker in V1 |
| 006 | Stock ledger as source of truth; balance rows derived; reservation model |
| 007 | Inventory valuation method; batch grain nullable from day one |
| 008 | Full double-entry in V1; journal append-only; posting synchronous |
| 009 | Partner context with roles; balances owned by Accounting |
| 010 | Module structure tiers; framework-free domain in tier 1 only |
| 011 | Error model, error codes, idempotency contract |
| 012 | RBAC permission and scope model |
| 013 | Aggregate mutability classification (append-only / state machine / master data) |
| 014 | Concurrency and locking strategy per critical operation |
| 015 | Document numbering strategy (depends on Q-4) |

---

## 9. What happens next

On answers to Q-1..Q-5: Phase 2 (domain analysis — bounded contexts, aggregates, context map, domain and integration events) against the §6 scope rather than the original 11 modules, then Phase 3 module architecture, then Phase 5 data architecture for phases 0–3 only. Detailed design for Purchasing and Sales is deliberately deferred until the ledgers exist, because designing documents before the ledgers they post to is the sequencing error identified in §4.5.

No implementation code until ADRs 001–008 are accepted.
