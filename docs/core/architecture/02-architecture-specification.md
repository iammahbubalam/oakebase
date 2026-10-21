# Oakebase — V1 Architecture Specification

Single-tenant ERP of companies, org units and locations · Spring Boot 4.1.1 · Java 25 · PostgreSQL 18
Status: draft for review · 2026-08-26 · No implementation code

> Companion document: `docs/core/architecture/01-requirement-audit.md` (Phase 1 audit, 430 lines).
> That document was written before requirements were clarified and **three of its assumptions are now wrong**
> (it assumes SaaS multi-tenancy, a 2–3 person team, and undecided currency). This specification supersedes it
> wherever they conflict. Corrections are listed in §1.3.

---

## Table of contents

1. [Executive summary](#1-executive-summary)
2. [Requirement audit](#2-requirement-audit)
3. [Architectural principles](#3-architectural-principles)
4. [Domain analysis and context map](#4-domain-analysis-and-context-map)
5. [Module architecture](#5-module-architecture)
6. [Package structure](#6-package-structure)
7. [Data architecture](#7-data-architecture)
8. [Inventory architecture](#8-inventory-architecture)
9. [Accounting architecture](#9-accounting-architecture)
10. [Purchasing and sales flows](#10-purchasing-and-sales-flows)
11. [Event architecture](#11-event-architecture)
12. [Authorization and scope](#12-authorization-and-scope)
13. [API architecture and error model](#13-api-architecture-and-error-model)
14. [Concurrency and consistency](#14-concurrency-and-consistency)
15. [Security architecture](#15-security-architecture)
16. [Observability](#16-observability)
17. [Testing architecture](#17-testing-architecture)
18. [CI/CD and configuration](#18-cicd-and-configuration)
19. [Governance rules](#19-governance-rules)
20. [Implementation roadmap](#20-implementation-roadmap)
21. [Risk register](#21-risk-register)
22. [ADR list](#22-adr-list)

---

## 1. Executive summary

### 1.1 What is being built

A single-tenant ERP: one deployment serves one business. Each new customer gets their own deployment, configured rather than modified. Within a deployment the system is multi-organization, with an optional tree of org units (who is responsible) and a tree of locations (where things physically are), with a supply chain able to move stock between locations — the operational shape of a Bangladeshi grocery/distribution business — perishable inventory, batch and expiry as first-class concerns.

V1 is the smallest system that is genuinely an ERP: **you can buy stock, hold it correctly, sell it, and the books balance.** Six modules of business capability on top of a foundation designed so that the seventh module does not require touching the first six.

### 1.2 Shape of the architecture

A **modular monolith** — and, honestly stated, that is the expected terminal architecture, not a stepping stone. One Spring Boot process, one PostgreSQL database, module boundaries enforced by a test that fails the build. No message broker, no service mesh, no gRPC, no Redis in V1.

Two append-only ledgers form the spine of the system: the **stock ledger** and the **general ledger**. Every quantity and every amount in the system is either a row in one of those ledgers or a derived value reconstructible from them. Master data owns identity and policy; ledgers own quantities and money. That single rule eliminates the largest defect class in ERP systems — the one where the operational screen and the accounts disagree and nobody can say which is right.

### 1.3 What changed from the Phase 1 audit

| Audit assumed | Actual requirement | Consequence |
|---|---|---|
| SaaS multi-tenancy; Postgres RLS mandatory | **Single-tenant per deployment** | `tenant_id` removed from every table. RLS removed. An entire class of bug — leaked request-scoped context, forgotten `where tenant_id = ?` predicates, cross-tenant reads — becomes unreachable rather than merely guarded against. This is the single largest simplification available to this project. |
| Team of 1–3, no fixed date | **Solo developer, ~1 month target** | Complexity budget is the binding constraint. Framework-free domain models with separate persistence models and mappers (audit §4.10 "tier 1") are **cut**. See §3.2. |
| Multi-currency undecided | **BDT only; Bangladesh only; multi-currency not needed soon** | No FX, no revaluation, no rate tables. A `currency_code` column is retained on documents and ledger lines as one-column insurance. |
| Batch/expiry deferrable | **Perishable goods are the business** | Batch and expiry move **into** V1. See §8.4. |

Everything else in the audit stands: ledger before documents, synchronous for invariants, no Kafka/gRPC/Redis, Partner instead of separate Customer and Supplier, modular monolith as terminal state.

### 1.4 The three decisions that matter most

1. **The general ledger is built in week 3, before the first document that posts to it.** Build the documents first and the ledger last, and the postings get retrofitted — which means every invoice, payment, receipt and adjustment created before the ledger existed is a hole that someone backfills by hand. Sequencing is the fix; no amount of later effort substitutes for it.
2. **Module boundaries are enforced mechanically, not by convention.** A convention that nothing checks is not a constraint, it is a preference. A boundary test that fails the build is worth more than any amount of architectural documentation.
3. **Layering is deliberately shallow.** JPA-annotated aggregates carrying real behaviour, two packages per module, no hexagonal ceremony. Under a one-month solo budget, the ceremony would consume the time that correctness tests need. §3.2 argues this in full.

---

## 2. Requirement audit

### 2.1 Contradictions in the brief, and their resolutions

| # | Contradiction | Resolution |
|---|---|---|
| C1 | "Small but architecturally excellent V1" vs a V1 list of 11 modules including Production | Cut to 6 business modules; Production deferred (§20) |
| C2 | "Modular first, distributed later" vs per-module microservice extraction plans as a V1 deliverable | Define data ownership and public API per module (free, useful now). Write no extraction plans. §3.3 |
| C3 | "Do not create abstractions until they solve a real problem" vs a prescribed 4-layer structure in all modules | The principle wins. §3.2 |
| C4 | "Do not introduce technology because it is popular" vs an evaluation list of Kafka, gRPC, Redis, k8s | Applied honestly, the principle rejects all four for V1. §3.4 |
| C5 | Customer and Supplier modules each owning balances, while Accounting owns AR/AP | Two writable sources of truth for the same money. Resolved by §4.3 and §9.5 |
| C6 | "Configurable workflows" vs a minimal V1 | A workflow engine is a product. V1 has fixed document state machines with optional steps switchable by configuration flag. |

### 2.2 Defect classes this architecture must make impossible

These are the recurring ways ERP codebases rot. Each one is cheap to prevent structurally and expensive to fix once data exists, so each is paired here with the mechanism that prevents it rather than with a guideline asking people not to do it.

| Defect class | Structural countermeasure in this architecture |
|---|---|
| No optimistic locking on stock and money | Ledgers are append-only; balances are derived rows with `@Version` (§8.2) |
| Services with no explicit transaction boundary | One application service method = one command = one transaction. Boundary test forbids `@Transactional` outside the application layer. |
| Tenant isolation left to application-level filtering | **Eliminated by requirement** — single-tenant |
| Request-scoped context leaking between requests | **Eliminated by requirement** — no tenant context exists |
| Double-entry not enforced | Ledger built before first posting document; balance enforced by aggregate invariant *and* deferred DB constraint (§9.3) |
| Soft delete declared, not enforced | Three explicit mutability classes, each with a mechanism (§7.5) |
| Schema managed by Hibernate `ddl-auto` | Already fixed — `validate` in `application.yaml`. Flyway owns all schema. |
| Cache infrastructure built before a bottleneck exists | Redis stays out of `core/pom.xml` until a profiled hotspot justifies it (§3.4) |
| Hand-written DTO sprawl | Records for all DTOs, stated in §19 |
| Duplicate exception types | One exception hierarchy, one error response shape (§13.3) |
| Inconsistent module structure | One module shape, verified by test (§6) |

The through-line: **every one of these is a convention that documentation alone cannot hold.** The highest-value investment in this architecture is therefore not any individual pattern. It is the enforcement layer — boundary tests, database constraints, revoked grants, reconciliation jobs — that makes conventions unbreakable by a tired solo developer at hour fifteen.

### 2.3 Open questions

Non-blocking for design; needed before the system issues a real invoice.

| # | Question | Why it matters | Design stance until answered |
|---|---|---|---|
| Q-1 | **Bangladesh VAT specifics** — Mushak 6.3 challan format, mandatory fields, whether invoice numbering must be gapless, NBR VAT-software listing requirements | Gapless numbering serialises document creation (§14.3). Challan fields may be mandatory on the invoice aggregate. | Sequence design supports both gapless and gapped; invoice carries an extensible reference block. **Confirm with an accountant.** |
| Q-2 | **POS / offline operation** | The Chaldal/Shwapno comparison implies retail outlets. Offline clients force client-generated IDs, sync and conflict resolution — a major fork. | UUIDv7 keys (§7.2) keep the door open at zero cost. No sync machinery built. |
| Q-3 | Credit-limit enforcement point: order, delivery, or invoice | Changes where the check runs | Default: at sales order confirmation |
| Q-4 | Negative stock permitted? | Changes an invariant | Default: denied, configurable per location |
| Q-5 | Landed cost on purchases (freight, duty into inventory value) | Affects valuation | Deferred; movement carries `unit_cost` so it can be added without changing the grain |
| Q-6 | Returns and credit notes | Common V1 omission | Signed ledger movements mean returns are data, not a new feature. Documents deferred to V1.1. |

---

## 3. Architectural principles

### 3.1 Principles retained from the brief

Modular monolith · DDD applied to boundaries rather than folder names · SOLID without abstraction for its own sake · module-first packaging · the database reinforcing module boundaries · no `ddl-auto` in production · architecture tests enforcing boundaries · security designed in rather than added · observability from day one · module-owned data · stable contracts.

### 3.2 Principle applied against the brief: shallow layering

The brief prescribes `domain / application / infrastructure / interface` inside all eleven modules. Two objections.

First, mechanically: **`interface` is a Java reserved word and cannot be a package name.** The proposed tree has never been compiled.

Second, and substantively: the value of a framework-free domain layer is the ability to replace the persistence technology and to test business rules without infrastructure. This project will never replace PostgreSQL, and Testcontainers makes infrastructure-backed tests fast enough that the second benefit is thin. Against that, the cost is concrete — duplicate models and hand-written mapping in every module that has real domain logic, which is exactly the modules where the time should go into correctness tests instead.

**Decision:** JPA-annotated aggregates that carry real behaviour. Business rules live in aggregate methods, not in services reading and writing anemic structs. Two packages per module. The `Inventory` aggregate root decides whether a movement is legal; `InventoryService` orchestrates and owns the transaction.

What is *not* being given up: module boundaries, data ownership, transaction discipline, immutability of ledgers, and mechanical enforcement of all four. Those are what make a system extensible over years. Layer count does not.

This is a reversible decision. Extracting a pure domain model from a rich JPA aggregate later is mechanical work. Recovering business logic that was scattered across transaction scripts is not — which is why *rich aggregates* is the part that is non-negotiable, and *framework-free* is the part being traded away.

### 3.3 Principle applied against the brief: extraction is a by-product, not a goal

An ERP's write path is transactionally coupled by nature: confirming an order reserves stock; delivering it issues stock and posts cost of goods sold; invoicing posts receivable and VAT. In one process that is one ACID transaction. Split across services it becomes a saga, and compensating a posted ledger entry is a reversing journal that a human accountant has to explain.

The scaling argument does not rescue it either. A mid-size ERP — even a busy distribution business — is tens of writes per second at peak. A single PostgreSQL instance does not notice that.

**Decision:** do the things that are free and independently valuable — no cross-module foreign keys, no cross-module table reads, explicit module APIs, module-owned schemas, events for side effects. Do not do the things that cost now — no broker, no RPC, no service discovery, no per-module deployables, no speculative extraction documents. If extraction is ever genuinely needed, the realistic candidates are a reporting/read-model service and an integrations gateway, both read-mostly and genuinely decoupled. Sales, Inventory and Accounting should be expected to stay together permanently.

### 3.4 Technology decisions

| Technology | V1 | Reasoning | Admission criterion |
|---|---|---|---|
| PostgreSQL 18 | **Yes** | Already in compose. Provides `uuidv7()`, `SELECT FOR UPDATE`, deferred constraints, partitioning, `jsonb`, generated columns — every mechanism this design depends on. | — |
| Flyway | **Yes** | Already present. All schema, forever. | — |
| Modularity framework | **No** | Module boundaries are this project's own: package structure plus assertions we write. No framework owns the module model, no framework dictates the package layout, and there is no version-compatibility dependency between the architecture and a third party's release schedule. | never |
| ArchUnit | **Yes** | Test-scope assertion library, not a framework — it asserts *our* rules and holds no opinion about how modules are defined. This is the enforcement layer §2.2 requires. | — |
| Testcontainers | **Yes** | Every DB test against real Postgres. Locking, deferred constraints and revoked grants cannot be tested on H2. Bump from the current 1.20.6. | — |
| OpenTelemetry + Micrometer | **Yes** | Cheap now; retrofitting correlation IDs is painful | — |
| Kafka | **No** | One deployable, zero external consumers, no replay requirement. A Postgres-backed outbox gives ordering, durability and idempotency at a fraction of the operational cost — and there is no second operator to run a broker. | A second deployable, or an external consumer needing replay |
| gRPC | **No** | No service-to-service traffic exists | First extracted service |
| Redis | **No** | No measured hotspot. A caching layer built before a profiler says where the cost is becomes dead weight that still has to be maintained. | A profiled read that a Postgres index cannot fix |
| Kubernetes | **Not required** | Compose locally, container on a host in production. Keep the app 12-factor so k8s remains a deployment detail. | Multi-instance or HA requirement |
| Lombok | Optional | Records cover DTOs; entities need little. Take it or leave it, but decide once. | — |

---

## 4. Domain analysis and context map

### 4.1 Context classification

| Context | Type | Justification |
|---|---|---|
| **Inventory** | **Core** | Where the business's competitive reality lives: perishables, batch, expiry, multi-location movement. Complexity here is inherent, not accidental. |
| **Accounting** | **Core** | Correctness is absolute and unforgiving; it is also the context most expensive to get wrong late |
| **Sales** | Core | Revenue path |
| **Purchasing** | Supporting | Structurally simpler than Sales — no reservation, no availability check |
| **Catalog** | Supporting | Master data, but the UoM and tax model constrain everything downstream |
| **Partner** | Supporting | Master data |
| **Organization** | Supporting | Structural; small |
| **Identity** | Generic | Solved problem; implement conventionally and move on |
| **Platform** | Generic | Cross-cutting mechanics: errors, idempotency, audit, sequences, events |

Effort should concentrate on Inventory and Accounting. Identity and Organization should be finished quickly and not revisited.

### 4.2 Context map

```mermaid
graph TB
    subgraph Foundation
        PLAT[Platform<br/>errors · idempotency · audit<br/>sequences · events]
        ID[Identity<br/>users · roles · permissions · scope]
        ORG[Organization<br/>organization · org unit · location]
    end

    subgraph "Master data"
        CAT[Catalog<br/>product · UoM · tax code · price]
        PTR[Partner<br/>party · customer role · supplier role]
    end

    subgraph "Ledgers — the spine"
        INV[Inventory<br/>stock ledger · balances<br/>reservations · batches]
        ACC[Accounting<br/>chart of accounts · journal<br/>AR/AP subledger]
    end

    subgraph "Business documents"
        PUR[Purchasing<br/>PO → GRN → bill → payment]
        SAL[Sales<br/>SO → delivery → invoice → receipt]
    end

    PUR -->|sync: post movement| INV
    PUR -->|sync: post journal| ACC
    SAL -->|sync: reserve · issue| INV
    SAL -->|sync: post journal| ACC
    SAL -->|sync: credit exposure| ACC

    PUR --> CAT
    PUR --> PTR
    SAL --> CAT
    SAL --> PTR
    INV --> CAT
    INV --> ORG
    ACC --> ORG
    ACC -.->|partner ref only| PTR

    ID --> ORG

    style INV fill:#2d4a3e,color:#fff
    style ACC fill:#2d4a3e,color:#fff
    style PLAT fill:#3a3a4a,color:#fff
```

Every arrow is a call into the target module's **published API**. No arrow represents a table read or an import of internal classes.

### 4.3 The data-ownership rule

The most consequential rule in this document, and the one that resolves contradiction C5:

> **A balance is never a stored field on a master-data entity.**

`product.quantity`, `customer.balance` and `supplier.balance` are the same mistake wearing three hats. Each creates a second writable source of truth for a number a ledger already owns, and the two drift.

- Stock quantities are owned by Inventory. `stock_balance` is a derived row, not a field on `product`.
- Receivables and payables are owned by Accounting, as journal lines against a control account tagged with a partner. There is no `balance` column on `partner`.
- A customer's credit **limit** is Partner policy. A customer's credit **exposure** is an Accounting query. The check reads both.

Anything a screen labels "customer balance" is a read model over the general ledger, and is read-only by construction.

### 4.4 Aggregates

| Context | Aggregate root | Contains | Invariants enforced by the root |
|---|---|---|---|
| Identity | `User` | roles, scope assignments | Active user has ≥1 scope assignment |
| Identity | `Role` | permission set | — |
| Organization | `Organization` | org units, locations, location types | Three separate trees (core plan 25): the legal company; org units (who is responsible - region, area, department), optional; locations (where things physically are - a store and its back room, a distribution centre, a factory). A location is *operated by* an org unit. What a location may do is its **capabilities** (`HOLD_STOCK`, `SELL`, `RECEIVE`), not its type. Stock moves between any two locations by transfer. |
| Catalog | `Product` | UoM conversions, tax code ref | Batch-tracked product must declare shelf life; base UoM immutable once movements exist |
| Partner | `Partner` | roles, addresses, contacts | Must hold ≥1 role; VAT registration unique |
| Inventory | `StockBalance` | — (one row per location × product × batch) | On-hand ≥ 0 unless the location permits negative; a new hold never exceeds what is on hand. *Amended 2026-09-26 (plan 17): reserved may later exceed on-hand — a recorded loss or a receipt reversal leaves existing holds untouched; the order finds out at delivery.* |
| Inventory | `StockMovement` | — (immutable) | Signed quantity ≠ 0; always references a source document |
| Inventory | `Batch` | — | Expiry ≥ manufacture date |
| Accounting | `JournalEntry` | journal lines | **Σ debits = Σ credits**; ≥2 lines; period open; immutable once posted |
| Accounting | `FiscalPeriod` | — | Non-overlapping; closing requires no unposted documents |
| Purchasing | `PurchaseOrder` | lines | Legal state transitions; receipt quantity ≤ ordered (+ tolerance) |
| Purchasing | `GoodsReceipt` | lines | Every line produces exactly one stock movement |
| Purchasing | `SupplierInvoice` | lines | Posts exactly one journal entry |
| Sales | `SalesOrder` | lines | Confirmation requires available stock and credit headroom |
| Sales | `Delivery` | lines | Consumes a reservation; produces stock movements |
| Sales | `SalesInvoice` | lines | Posts exactly one journal entry |

**Transaction rule:** one aggregate per transaction is the default. The deliberate exceptions are the document→ledger postings (§10), which are cross-aggregate by necessity because the invariant spans them. Those exceptions are enumerated and finite; no others are permitted without an ADR.

---

## 5. Module architecture

### 5.1 Module summary

| Module | Owns | Publishes | Depends on |
|---|---|---|---|
| `shared` | Value types: `Money`, `Quantity`, `DocumentRef`. No behaviour beyond arithmetic. | everything | nothing |
| `platform` | Error model, idempotency store, audit log, document sequences, event infrastructure, security filter | all | `shared` |
| `identity` | `user`, `role`, `permission`, `user_role_scope` | `CurrentUser`, `AuthorizationService`, `ScopeQuery` | `organization` |
| `organization` | `organization`, `org_unit`, `location`, `location_type` | `OrganizationQuery`, `LocationQuery`, `OrgUnitQuery`, `LocationReachQuery` | — |
| `catalog` | `product`, `category`, `uom`, `uom_conversion`, `tax_code`, `price_list` | `ProductQuery`, `UomConverter`, `TaxCodeQuery`, `PriceQuery` | — |
| `partner` | `partner`, `partner_role`, `partner_address`, `partner_contact` | `PartnerQuery`, `CreditPolicyQuery` | — |
| `inventory` | `stock_movement`, `stock_balance`, `stock_reservation`, `batch` | `StockLedger` (post/reverse), `StockAvailabilityQuery`, `ReservationService` | `catalog`, `accounting`, `organization` |
| `accounting` | `account`, `fiscal_year`, `fiscal_period`, `journal_entry`, `journal_line`, `allocation` | `PostingService`, `LedgerQuery`, `PartnerExposureQuery` | `organization` |
| `purchasing` | `purchase_order`, `goods_receipt`, `supplier_invoice`, `supplier_payment` | `PurchaseOrderQuery` | `inventory`, `accounting`, `catalog`, `partner`, `organization` |
| `sales` | `sales_order`, `delivery`, `sales_invoice`, `customer_receipt` | `SalesOrderQuery` | `inventory`, `accounting`, `catalog`, `partner`, `organization` |

### 5.2 Dependency matrix

Rows depend on columns. `A` = calls published API. Blank = no dependency. **No cell may ever contain a table read or an internal import.**

|              | shared | platform | identity | org | catalog | partner | inventory | accounting | purchasing | sales |
|--------------|:------:|:--------:|:--------:|:---:|:-------:|:-------:|:---------:|:----------:|:----------:|:-----:|
| `shared`     |        |          |          |     |         |         |           |            |            |       |
| `platform`   |   A    |          |          |     |         |         |           |            |            |       |
| `identity`   |   A    |    A     |          |  A  |         |         |           |            |            |       |
| `org`        |   A    |    A     |          |     |         |         |           |            |            |       |
| `catalog`    |   A    |    A     |          |     |         |         |           |            |            |       |
| `partner`    |   A    |    A     |          |     |         |         |           |            |            |       |
| `inventory`  |   A    |    A     |          |  A  |    A    |         |           |            |            |       |
| `accounting` |   A    |    A     |          |  A  |         |   A¹    |           |            |            |       |
| `purchasing` |   A    |    A     |          |  A  |    A    |    A    |     A     |     A      |            |       |
| `sales`      |   A    |    A     |          |  A  |    A    |    A    |     A     |     A      |            |       |

¹ Reference only — Accounting stores `partner_id` on journal lines to form the AR/AP subledger. It does not read Partner's tables.

The matrix is strictly lower-triangular: **there are no cycles**, and this is verified by the boundary test rather than by inspection. Purchasing and Sales are siblings that never reference each other.

**Nothing depends on `identity`, and that is deliberate.** Every module needs an authorization
check — an inventory adjustment, a journal posting, a product edit. But `identity` already depends
on `organization`, because a scope assignment points at an org unit or a location. If `organization`
imported `identity` back for its own permission checks, that is a cycle, and the boundary test
would fail the build.

The contract is therefore inverted. `platform/api/security` declares `AuthorizationService`,
`CurrentUser`, `Permission` and `ScopeRef`; `identity` provides the implementation. Every module
already depends on `platform`, so every module can ask the question, and none of them learns that
`identity` exists:

```java
// inventory/internal/service/StockAdjustmentService.java
authorization.require(Permission.INVENTORY_ADJUST, ScopeRef.location(cmd.locationId()));
```

That is also what keeps the check in the application service rather than a controller. A filter or
an interceptor only sees HTTP requests; scheduled jobs, event handlers and import routines do not
come through one, and a controller-level check silently exempts every one of them.

### 5.3 Why Purchasing and Sales sit on top

They are *orchestrators*. A purchase order does not own stock or money; it instructs Inventory and Accounting, which do. Keeping documents above ledgers, never beside them, is what makes the ledgers reusable by Production later — a work order is just another source document producing signed stock movements, and Inventory never learns that manufacturing exists.

---

## 6. Package structure

```
com.oakebase
├── OakebaseApplication.java
├── shared/
│   ├── Money.java  Quantity.java  DocumentRef.java
│   └── package-info.java
├── platform/
│   ├── api/          ErrorCode · DomainException · AuditEvent · SequenceService
│   └── internal/     error/ · idempotency/ · audit/ · sequence/ · events/ · security/
├── identity/
│   ├── api/          CurrentUser · AuthorizationService · ScopeQuery · Permission
│   └── internal/
├── organization/
│   ├── api/
│   └── internal/
├── catalog/
│   ├── api/
│   └── internal/
├── partner/
│   ├── api/
│   └── internal/
├── inventory/
│   ├── api/          StockLedger · StockAvailabilityQuery · ReservationService
│   │                 MovementCommand · MovementType · events
│   └── internal/
│       ├── domain/   StockBalance · StockMovement · Batch · Reservation  (rich aggregates)
│       ├── service/  application services — transaction boundary lives here
│       ├── persistence/ Spring Data repositories
│       └── web/      controllers, request/response records
├── accounting/
│   ├── api/          PostingService · LedgerQuery · PartnerExposureQuery · JournalCommand
│   └── internal/     domain/ · service/ · persistence/ · web/
├── purchasing/
│   ├── api/
│   └── internal/     domain/ · service/ · persistence/ · web/
└── sales/
    ├── api/
    └── internal/     domain/ · service/ · persistence/ · web/
```

**Rules, all machine-verified:**

1. A module may import another module's `api/` package. Importing `internal/` fails the build.
2. `shared` and `platform` are importable by all; they import no business module.
3. `internal/domain` classes may not import `org.springframework.*`. (JPA annotations are permitted — see §3.2.)
4. `@Transactional` appears only in `internal/service`. Not in controllers, not on repositories, not on aggregates.
5. No controller contains business logic; it maps request → command → response and nothing else.
6. Never use `interface` as a package name — reserved word. `web` for HTTP, `api` for the published contract.

Simple modules (`organization`, `catalog`, `partner`, `identity`) may collapse `internal/` to a flat package until they grow. Inventory, Accounting, Purchasing and Sales use the full split from the start.

---

## 7. Data architecture

### 7.1 Schema ownership

One PostgreSQL database, one schema per module: `platform`, `identity`, `organization`, `catalog`, `partner`, `inventory`, `accounting`, `purchasing`, `sales`.

Schemas cost nothing now and provide two benefits: cross-module table access becomes visible in code review (a qualified name from the wrong schema is obvious), and the first step of any hypothetical extraction is already done.

**Foreign keys stop at module boundaries.** Within a module, FKs are used freely — they are the cheapest correctness mechanism available. Across modules, an ID is stored as a plain `uuid` column with no constraint, and referential integrity is the responsibility of the calling module's validation. This is the one place where database-level correctness is traded for boundary integrity, and it is the standard trade.

### 7.2 Keys, types and conventions

| Concern | Decision |
|---|---|
| Primary keys | **UUIDv7, from a maintained generator — never hand-rolled.** Entities use Hibernate's `@UuidGenerator(style = Style.VERSION_7)`; rows written by raw SQL use Postgres 18's `DEFAULT uuidv7()`. Time-ordered, so inserts append instead of scattering the index — the reason plain UUIDv4 is a bad key, and the reason that historic objection to UUID keys no longer applies. |
| Money | `NUMERIC(19,4)`. Four decimals for storage so intermediate arithmetic does not lose paise; rounded to 2 for presentation and settlement. **Never `double`, never `float`.** |
| Quantity | `NUMERIC(19,6)`. Grocery and dairy trade in fractional kilograms and litres. |
| Currency | `currency_code varchar(3) NOT NULL DEFAULT 'BDT'` with a `CHECK (~ '^[A-Z]{3}$')`, on documents and journal lines. Cheap insurance; no FX machinery. **Never `char(n)`** — Postgres stores it as `bpchar` and space-pads to width, so `'BD'` and `'BD '` compare unequal in some contexts, and Hibernate refuses the type against a `String` field with `wrong column type encountered`. |
| Timestamps | `timestamptz`, UTC. Hibernate already configured with `jdbc.time_zone: UTC`. |
| Business time | **`occurred_at timestamptz`** on every document and ledger movement — when it happened in the business. Reports, ledgers and period filtering use this. |
| System time | **`created_at timestamptz`** — when this system was told. Audit and debugging use this. |
| Audit columns | `created_at`, `created_by`, `updated_at`, `updated_by` on all mutable tables, via JPA auditing |
| Optimistic locking | `version bigint` on every mutable aggregate root |
| Naming | `snake_case`, singular table names, `*_id` for references |
| Enums | Stored as `varchar` with a `CHECK` constraint. Not Postgres enum types (painful to alter), not ordinals (catastrophic on reorder). |

**Why identity is not hand-rolled.** An id generator looks like fifty trivial lines and behaves like fifty lines of concurrency code — clock skew, sequence exhaustion within a millisecond, and monotonicity across restarts are all easy to get subtly wrong and hard to detect until a duplicate key surfaces in production. Hibernate and PostgreSQL both ship a tested implementation. Use theirs.

**Why business time and system time are separate columns.** They are equal only when work is entered as it happens, which in an ERP is the exception. Goods arrive Thursday evening and are keyed on Sunday. A June expense is posted on 3 July during close. A stock count happens Friday and reaches the system Monday. With a single timestamp, every one of those forces a choice between a wrong report and a falsified audit trail, and month-end close becomes impossible — which is why SAP carries document date, posting date and entry date as three distinct fields.

The rule: **`occurred_at` drives anything an accountant or a stock report reads; `created_at` drives anything an auditor or a developer reads.** They are populated identically in the common case and cost one column, and retrofitting the split after ledgers hold real data means backfilling every row from a guess.

Business time is `timestamptz`, never `date`: two sales in the same shop on the same afternoon still need a definite order.

### 7.3 Core ERD — the ledgers

```mermaid
erDiagram
    STOCK_MOVEMENT {
        uuid id PK
        uuid location_id
        uuid product_id
        uuid batch_id "nullable"
        numeric quantity "SIGNED"
        numeric unit_cost
        numeric total_cost
        varchar movement_type
        varchar source_doc_type
        uuid source_doc_id
        uuid source_doc_line_id
        timestamptz occurred_at "business time"
        timestamptz created_at "system time"
        uuid created_by
    }
    STOCK_BALANCE {
        uuid location_id PK
        uuid product_id PK
        uuid batch_id PK "NIL uuid when untracked"
        numeric quantity_on_hand
        numeric quantity_reserved
        numeric avg_unit_cost
        numeric total_value
        bigint version
    }
    STOCK_RESERVATION {
        uuid id PK
        uuid location_id
        uuid product_id
        uuid batch_id "nullable"
        numeric quantity
        varchar source_doc_type
        uuid source_doc_id
        varchar status
        timestamptz expires_at
    }
    BATCH {
        uuid id PK
        uuid product_id
        varchar batch_no
        date manufactured_on
        date expires_on
        varchar status
    }
    JOURNAL_ENTRY {
        uuid id PK
        varchar entry_no UK
        uuid organization_id
        uuid location_id
        uuid fiscal_period_id
        timestamptz occurred_at "business time — the posting date"
        varchar source_doc_type
        uuid source_doc_id
        uuid reversal_of_id "nullable"
        timestamptz created_at "system time — when it was keyed"
        uuid created_by
    }
    JOURNAL_LINE {
        uuid id PK
        uuid journal_entry_id FK
        int line_no
        uuid account_id
        numeric debit
        numeric credit
        char currency_code
        uuid partner_id "nullable — forms AR/AP subledger"
        varchar description
    }
    ACCOUNT {
        uuid id PK
        varchar code UK
        varchar name
        varchar account_type
        varchar normal_balance
        uuid parent_id "nullable"
        boolean is_postable
        varchar status
    }
    FISCAL_PERIOD {
        uuid id PK
        uuid fiscal_year_id FK
        int period_no
        date starts_on
        date ends_on
        varchar status
    }

    STOCK_MOVEMENT }o--|| BATCH : "may reference"
    STOCK_BALANCE }o--|| BATCH : "may reference"
    JOURNAL_ENTRY ||--|{ JOURNAL_LINE : contains
    JOURNAL_LINE }o--|| ACCOUNT : posts_to
    JOURNAL_ENTRY }o--|| FISCAL_PERIOD : belongs_to
    JOURNAL_ENTRY }o--o| JOURNAL_ENTRY : reverses
```

`STOCK_BALANCE` uses the nil UUID rather than `NULL` for `batch_id` on untracked products, because `NULL` in a primary key does not behave as required for uniqueness.

### 7.4 Index strategy

Indexes are designed with the queries, not added after a slow report.

| Table | Index | Serves |
|---|---|---|
| `stock_movement` | `(location_id, product_id, occurred_at)` | Ledger replay, stock card report |
| `stock_movement` | `(source_doc_type, source_doc_id)` | Document → movements traceability |
| `stock_balance` | PK `(location_id, product_id, batch_id)` | The hot lookup on every issue |
| `stock_balance` | partial `(product_id) WHERE quantity_on_hand > 0` | Availability across locations |
| `stock_reservation` | `(source_doc_type, source_doc_id)`, `(status, expires_at)` | Release on cancel; expiry sweep |
| `batch` | `(product_id, expires_on)` | FEFO picking and expiry alerts |
| `journal_line` | `(account_id, partner_id)` | **AR/AP subledger — the single most important index in Accounting** |
| `journal_line` | `(journal_entry_id, line_no)` | Entry retrieval |
| `journal_entry` | `(fiscal_period_id, occurred_at)`, `(source_doc_type, source_doc_id)` | Trial balance; document traceability |
| documents | `(location_id, status, document_date)`, unique `(document_no)` | Work lists; numbering uniqueness |

Ledger tables grow without bound. Partitioning `stock_movement` and `journal_line` by fiscal year is the planned remedy — **not implemented in V1**, but the `occurred_at` columns make it a migration rather than a redesign. `journal_line` carries its own `occurred_at` (filled by a trigger from its entry) so the partition key is on the table itself; `journal_entry` stays an ordinary table - its inbound foreign keys and unique constraints do not contain the key (plan 25 audit).

### 7.5 Mutability classes

Every table is assigned exactly one class, recorded in its module's documentation. Declaring a single deletion policy across all tables is how "soft delete" ends up documented but unenforced — the policy stops fitting most of the tables it covers.

| Class | Rule | Mechanism | Tables |
|---|---|---|---|
| **Append-only** | No `UPDATE`, no `DELETE`, ever. Corrections are new opposing rows. | `REVOKE UPDATE, DELETE` from the application role. Not a code comment — a grant. | `journal_entry`, `journal_line`, `stock_movement`, `audit_log`, `allocation` |
| **State-machine** | Mutable only via explicit transitions; terminal states frozen; every transition audited | Aggregate method guards + `@Version` | all documents in `purchasing` and `sales` |
| **Master data** | Editable, `@Version`, archivable via `status`, never hard-deleted once referenced | Status column + validation | `product`, `partner`, `location`, `user`, `account` |

Point three of §2.2 turns on this: **a revoked grant cannot be forgotten at 3am.** A `where deleted = false` can.

### 7.6 Platform tables

| Table | Purpose |
|---|---|
| `idempotency_key` | `(endpoint, key)` unique; stores request hash, response status and body. Replay returns the stored response. |
| `document_sequence` | `(scope_id, series, fiscal_year_id)` → `next_value`. Locked with `SELECT FOR UPDATE` (§14.3). |
| `audit_log` | Append-only. Actor, action, entity type/id, `before`/`after` as `jsonb`, reason, correlation ID. |
| `outbox` | Our transactional outbox. Event id, type, payload `jsonb`, `occurred_at`, `published_at`, `attempts`, `last_error`. Written in the producing transaction; drained by a poller. |

---

## 8. Inventory architecture

### 8.1 Source of truth

The **stock ledger** (`stock_movement`) is the sole source of truth. Rules:

- Every movement is signed: `+` receipt, `−` issue. Transfers are a movement pair, one out and one in, in a single transaction.
- No movement exists without a source document. No document changes stock except through a movement.
- Movements are never updated or deleted. A reversal is a new movement with the opposite sign referencing the original.

Because movements are signed, **returns, wastage, spoilage, shrinkage and production output are all data, not features.** They are movement types over the same structure. This is why `MovementType` is an open list and the ledger schema does not change when the business adds a case.

### 8.2 Balance as derived state

`stock_balance` is a derived row updated in the same transaction as the movement, carrying `version` for optimistic locking. It exists purely for read performance — availability checks cannot replay the ledger.

It must be **reconstructible by replay**, and a reconciliation job proves it: sum all movements per `(location, product, batch)` and assert equality with every balance row. This runs in CI against generated data and on a schedule in production. It is the test that keeps the derived state honest, and it is the difference between a ledger architecture and a ledger-shaped one.

### 8.3 Reservation

Availability is not on-hand:

```
available = quantity_on_hand − quantity_reserved
```

- Sales order confirmation creates a reservation (synchronously — §11.1).
- Delivery converts the reservation into a negative movement.
- Order cancellation, or reservation expiry, releases it.
- Expired reservations are swept by a scheduled job; without expiry, abandoned orders permanently sterilise stock.

Without this separation, confirmed orders and physical stock diverge, which is the most common ERP complaint in existence.

### 8.4 Batch, expiry and perishables

In V1, because perishable goods are the actual business.

- `batch_id` is part of the ledger and balance **grain** from day one — nullable for untracked products. Adding it to the grain later would migrate every stock row; adding it now is a column.
- `Batch` carries `batch_no`, `manufactured_on`, `expires_on`, `status`.
- `product.is_batch_tracked` drives whether a movement requires a batch. Issuing a batch-tracked product without a batch is rejected by the aggregate.
- Expiry reporting and blocking of expired batches: **in V1**.
- FEFO (first-expired-first-out) automatic picking: **V1.1**. The data supports it; the picking strategy is deferred.

### 8.5 Valuation

**Moving weighted average.** On receipt:

```
new_avg = (existing_qty × existing_avg + received_qty × received_cost)
          ÷ (existing_qty + received_qty)
```

Issues are valued at the current average, which becomes the COGS amount posted to the ledger.

FIFO is deliberately rejected for V1: it requires cost layers — a second append-only structure with consumption tracking — roughly doubling the complexity of the valuation code. It can be added later as an alternative strategy because movements already carry `unit_cost` and `total_cost`.

**There is no `ValuationMethod` enum.** A configuration enum with exactly one implemented branch is an unmade decision wearing a costume, and it makes every downstream calculation defensive for no benefit.

### 8.6 Availability, negative stock, and the transfer invariant

- Availability checks read `stock_balance` — one indexed primary-key lookup.
- Negative stock is denied by default, configurable per location (Q-4). The check lives in the `StockBalance` aggregate, so no caller can bypass it.
- An inter-location transfer is a document (plan 23): request, dispatch, receive. Dispatch moves the stock into the organization's system in-transit location and receiving moves it out, so stock is always at exactly one place. If real transit time must be modelled, the standard remedy is a transit pseudo-location — which this design supports without schema change, and which is the reason not to invent a bespoke in-transit state now.

---

## 9. Accounting architecture

### 9.1 Scope

**In V1:** chart of accounts, fiscal year and periods, journal with entries and lines, the posting engine, AR/AP subledgers, payment allocation, trial balance.

**Out of V1:** financial statement generation, multi-currency revaluation, tax return preparation, cost centres, budgets, consolidation, automated period-end accruals.

The ledger's *shape* must not preclude any of those. Its *features* need not include them.

### 9.2 Full double-entry, decided

There is no cheap simplified ledger that upgrades later. A partial ledger is not 60% of an accounting system; it is 0% of one plus a data migration.

### 9.3 Invariants and their enforcement

| Invariant | Enforced by |
|---|---|
| Σ debits = Σ credits, per entry | `JournalEntry` aggregate method **and** a deferred `CHECK`/trigger at commit |
| ≥ 2 lines per entry | Aggregate |
| A line has debit **or** credit, not both, never both zero | `CHECK` constraint |
| Only postable (leaf) accounts receive lines | Aggregate, validated against `account.is_postable` |
| No posting into a closed period | Aggregate reads `FiscalPeriod.status` inside the posting transaction |
| Entries immutable once posted | `REVOKE UPDATE, DELETE` on `journal_entry` and `journal_line` |
| Corrections are reversing entries | `reversal_of_id`; the reversal is a new entry, and the original is never touched |

Belt and braces on the balance invariant is intentional. The aggregate check gives a clean domain error; the database constraint means that even a code path that bypasses the aggregate — a migration, a repair script, a future developer — cannot leave the books unbalanced.

### 9.4 Fiscal calendar

- Fiscal year is **configurable**, defaulting to **July–June** (Bangladesh convention).
- Twelve periods per year, each `OPEN` or `CLOSED`.
- Closing a period requires no unposted documents within it.
- Reopening a closed period is a permissioned, audited action — not a normal operation.

### 9.5 AR/AP subledgers

The subledgers are **not separate tables.** A receivable is a journal line against the AR control account carrying a `partner_id`. Payables are the same against AP.

```
Customer balance = Σ(debit − credit) on journal_line
                   WHERE account_id = AR control AND partner_id = X
```

This is why `(account_id, partner_id)` is the most important index in the module. The benefit is structural: **the subledger cannot drift from the general ledger, because it is the general ledger.** The alternative — separate AR tables kept in sync — is the design that produces reconciliation work forever.

`allocation` records which money closed which receivable or payable, and for how much. It matches two *open items* - journal lines on a control account that name a party - so partial payments, one payment across several invoices, money paid ahead of any invoice and the undoing of a mistake are all expressible. This is genuinely additional information not derivable from the ledger, so it earns its own append-only table. (It replaced the first design, `payment_allocation`, which matched whole journal entries and allowed one invoice per payment; see core plan 43, X3.)

Matches are written and read through three published surfaces, none of which stores a balance (rule 1): `SettlementService.settle` takes one receipt or payment and the several bills it settles, named as documents, and writes all the matches or none; `SettlementService.unapply` takes one match back whole, as a row of its own, audited; and `OpenItemQuery` reads a party's open items and the aging of a kind of party **as of a business date** - the end of that day in the organization's own zone, counting a match only when both of its documents had happened by then. The aging columns are the organization's setting `accounting.aging.bucket_days`, read when the report runs, so changing it re-slices every aging and rewrites nothing. A reversed entry never appears as an open item (its mirror nets it out), and a match that was undone is a correction, not an event: it never counts as of any date. Writers take their locks in one fixed order - the involved entries, then the bills' open lines, then the money's - and an undo takes the same two lines bill-first, so settling and undoing cannot deadlock.

### 9.6 Standard postings

Recorded here because they are the contract between documents and the ledger.

| Event | Debit | Credit |
|---|---|---|
| Goods receipt | Inventory | Goods Received Not Invoiced |
| Supplier invoice | GRNI, VAT Input | Accounts Payable *(partner tagged)* |
| Supplier payment | Accounts Payable *(partner tagged)* | Bank / Cash |
| Delivery (COGS) | Cost of Goods Sold | Inventory |
| Sales invoice | Accounts Receivable *(partner tagged)* | Sales Revenue, VAT Output |
| Customer receipt | Bank / Cash | Accounts Receivable *(partner tagged)* |
| Stock adjustment ↑ | Inventory | Inventory Gain |
| Stock adjustment ↓ / wastage | Inventory Loss / Wastage | Inventory |

GRNI exists so that receiving goods and receiving the bill are independent events — which they are, and which a design without GRNI cannot represent.

Wastage having its own expense account is a deliberate accommodation of the perishables business: spoilage needs to be visible as a distinct number, not buried in adjustments.

### 9.7 VAT

Bangladesh standard VAT is 15%, with reduced and zero rates by product category. Design stance:

- `tax_code` in Catalog: rate, inclusive/exclusive flag, input and output account references.
- Products reference a tax code; documents snapshot the **rate at document date**, because rates change and historical documents must not.
- Input VAT (purchases) and output VAT (sales) post to separate accounts.
- Mushak 6.3 challan formatting, and whether invoice numbering must be gapless, remain **Q-1** — to be confirmed with an accountant. The design supports either answer.

No tax *engine*. A tax code with a rate covers the requirement; a rules engine does not.

---

## 10. Purchasing and sales flows

### 10.1 Purchase flow

```mermaid
sequenceDiagram
    participant U as User
    participant P as Purchasing
    participant I as Inventory
    participant A as Accounting

    U->>P: Create PO
    Note over P: DRAFT → APPROVED<br/>no stock, no ledger

    U->>P: Receive goods (GRN)
    activate P
    Note over P,A: single transaction
    P->>I: postMovements(+qty, unit_cost, batch)
    I-->>P: movement ids
    P->>A: post(Dr Inventory / Cr GRNI)
    A-->>P: journal entry id
    deactivate P

    U->>P: Record supplier invoice
    activate P
    P->>A: post(Dr GRNI, Dr VAT Input / Cr AP[partner])
    deactivate P

    U->>P: Pay supplier
    activate P
    P->>A: post(Dr AP[partner] / Cr Bank) + allocate to invoices
    deactivate P
```

Purchase requisitions and approval chains are **configurable-optional** and off by default. Partial receipt against a PO is supported; over-receipt beyond tolerance is rejected.

### 10.2 Sales flow

```mermaid
sequenceDiagram
    participant U as User
    participant S as Sales
    participant I as Inventory
    participant A as Accounting

    U->>S: Confirm sales order
    activate S
    Note over S,A: single transaction — all checks synchronous
    S->>I: checkAvailability()
    I-->>S: available
    S->>A: partnerExposure(partnerId)
    A-->>S: outstanding AR
    Note over S: exposure + order ≤ credit limit?
    S->>I: reserve(qty)
    I-->>S: reservation ids
    deactivate S

    U->>S: Deliver
    activate S
    S->>I: consumeReservation → postMovements(−qty)
    I-->>S: movements + COGS value
    S->>A: post(Dr COGS / Cr Inventory)
    deactivate S

    U->>S: Invoice
    activate S
    S->>A: post(Dr AR[partner] / Cr Revenue, Cr VAT Output)
    deactivate S

    U->>S: Receive payment
    activate S
    S->>A: post(Dr Bank / Cr AR[partner]) + allocate
    deactivate S
```

Quotations are optional and off by default. Delivery may be partial. Invoicing may be per-delivery or consolidated across deliveries.

### 10.3 Why every one of those arrows is synchronous

This is the direct disagreement with the brief's event-driven-by-default preference, and it is the most important design argument in the document.

If stock reservation happens asynchronously after order confirmation, two concurrent orders for the last unit both confirm. You have sold stock you do not have, and the failure surfaces seconds later in a consumer where there is no user to tell and no order to reject. The same reasoning applies to credit limits and to ledger posting.

**The rule, stated for §19:**

> An event may not be the mechanism by which an invariant is maintained.
> Events carry facts about the past. They do not enforce rules about the present.

"Synchronous" here means a direct call into another module's **published API** — a stable in-process contract. That coupling is normal and correct. What remains forbidden is coupling to another module's tables or internal classes.

---

## 11. Event architecture

### 11.1 Classification

| Interaction | Mode | Why |
|---|---|---|
| Order confirm → reserve stock | **Sync**, same transaction | Overselling is an invariant violation; the command must be able to fail |
| Order confirm → credit check | **Sync**, read | Must be able to reject |
| Delivery → stock issue | **Sync**, same transaction | Document and ledger must agree or neither exists |
| Any document → journal posting | **Sync**, same transaction | Guarantees `Double-entry not enforced` cannot recur |
| Anything → audit log | **Async**, durable | Side effect |
| Anything → notification / email | **Async**, durable | Failure tolerable; third parties are slow |
| Anything → read models, reports | **Async**, durable | Eventually consistent by definition |
| Expiry alerts, reorder alerts | **Async**, durable | Side effect |
| Future external integration | **Async**, durable, retryable | Third party unreliable |

### 11.2 Mechanism

**Our own transactional outbox.** No framework, no broker.

1. The producing application service writes the event to the `outbox` table **in the same transaction** as the state change. Either both land or neither does — which is the entire point, and the failure mode the brief correctly warns about (commit succeeds, publish fails, event lost) becomes unreachable.
2. A `@Scheduled` poller claims a batch of unpublished rows with `SELECT ... FOR UPDATE SKIP LOCKED`, dispatches each to its handlers, and stamps `published_at` on success.
3. Failures increment `attempts` and record `last_error`; the row stays unpublished and is retried with backoff. Past a threshold it is left for inspection and alerted on — a dead-letter state without a dead-letter queue.
4. `SKIP LOCKED` means a second application instance can drain the same table safely without coordination.

Roughly 150 lines: one table, one entity, one poller, one dispatcher. In exchange the module model stays ours — no framework decides what a module is, what a published API looks like, or which Boot version we may run.

In-process dispatch to handlers uses Spring's plain `ApplicationEventPublisher` / `@TransactionalEventListener(AFTER_COMMIT)`. That is core Spring, not a modularity framework, and it carries no opinion about module structure.

### 11.3 Event catalogue

All events are past-tense facts, immutable, carrying IDs rather than object graphs.

| Event | Producer | Consumers | Guarantee |
|---|---|---|---|
| `StockMovementPosted` | inventory | audit, read models, reorder alerts | At-least-once, durable |
| `StockBelowReorderLevel` | inventory | notifications | At-least-once |
| `BatchNearingExpiry` | inventory (scheduled) | notifications | At-least-once |
| `JournalEntryPosted` | accounting | audit, read models | At-least-once, durable |
| `FiscalPeriodClosed` | accounting | audit, notifications | At-least-once |
| `PurchaseOrderApproved` | purchasing | audit, notifications | At-least-once |
| `GoodsReceived` | purchasing | audit, read models | At-least-once |
| `SalesOrderConfirmed` | sales | audit, notifications | At-least-once |
| `DeliveryCompleted` | sales | audit, read models | At-least-once |
| `InvoiceIssued` | sales / purchasing | audit, notifications | At-least-once |
| `PaymentRecorded` | sales / purchasing | audit, read models | At-least-once |

**Every handler must be idempotent** — at-least-once delivery means duplicates will occur. Handlers key on the event ID and no-when-seen.

Event versioning in V1: additive changes only (new optional fields). A breaking change means a new event type, since there is exactly one deployable and both ends ship together.

---

## 12. Authorization and scope

### 12.1 Model

```mermaid
graph LR
    U[User] -->|assignment| RS[Role @ Scope]
    RS --> R[Role]
    R --> P[Permission<br/>RESOURCE.ACTION]
    RS --> SC[Scope<br/>ORGANIZATION / ORG_UNIT / LOCATION + id]
```

A permission grants the **verb** — `INVENTORY.ADJUST`, `SALES.CREATE`, `ACCOUNTING.POST`, `ACCOUNTING.CLOSE_PERIOD`. A scope assignment grants the **where** — this user holds this role at organization O, org unit U (a region, an area), or location L (a store, a warehouse).

**Authorization = permission held AND target within an assigned scope. Both checks, always.** A permission check without a scope check is a cross-location data leak, and it is the specific hazard of a multi-location system.

Scope is hierarchical, and a grant covers **everything under it**: an assignment at organization level implies every org unit and location; at an org unit, every location that org unit operates (its own, and the sub-locations that name no org unit of their own) and the org units beneath it; at a location, that location and the locations inside it. A location's *effective* org unit is its own, else the nearest ancestor location's. Restructuring needs authority over the **container** (the parent location, else the operating org unit, else the organization) and is audited - never only over the thing itself (core plan 25).

### 12.2 Enforcement

- Enforced at the **application service** boundary, never in controllers. Controllers are one entry point among several; scheduled jobs and event handlers are others, and a controller-only check silently exempts every one of them.
- Scope is a **query concern** too: list endpoints filter by assigned scope through a shared `ScopeQuery` helper, so it cannot be forgotten per-endpoint.
- Direct-id access is checked against scope on every read of a scoped entity. The negative test in §17 exists specifically for this.

### 12.3 Deliberate omissions

Role hierarchy and inheritance (compose permission sets instead — inheritance produces "why can this user do that" incidents that take hours to unpick), dynamic policy engines, per-record ACLs, delegation, temporary elevation. None are needed; all are expensive.

Since this is single-tenant, there is no cross-tenant boundary to defend. **Location is the boundary that matters**, and it is an authorization concern rather than an isolation concern — which is a much cheaper problem, and the reason the RLS machinery from the Phase 1 audit is gone.

---

## 13. API architecture and error model

### 13.1 Conventions

- REST over JSON. `/api/v1` prefix; the deprecation policy is decided now, while there are zero clients.
- Resource-oriented for master data; **command-oriented for state transitions** — `POST /api/v1/sales-orders/{id}/confirm`, not a `PATCH` that sets `status`. A state transition is an operation with rules, not a field assignment, and modelling it as a field assignment is how business logic ends up in controllers.
- Records for all DTOs. **Entities are never exposed.**
- Bean Validation on request records; violations map to `400` with per-field detail.
- Cursor pagination on anything unbounded (ledgers, documents). Offset pagination degrades badly and invites deep-page scans.
- Filtering and sorting via an explicit allow-list of fields — never a pass-through to JPA criteria.

### 13.2 Idempotency

`Idempotency-Key` is **required** on every state-changing endpoint. Stored per `(endpoint, key)` with a request hash and the response snapshot; a replay returns the stored response without creating a second document or ledger entry. Same key with a different request body is a `409`.

This is the structural fix for the duplicate-payment and duplicate-order hazards. It is deliberately a server-side guarantee, not a client-side responsibility.

### 13.3 Error model

`application.yaml` already sets `include-message: never` and `include-stacktrace: never` — correct, and it makes an explicit error contract mandatory rather than optional, since without one every failure is an opaque 500.

```json
{
  "code": "INVENTORY.INSUFFICIENT_STOCK",
  "message": "Insufficient stock for product SKU-1042 in location DHK-01",
  "correlationId": "01931a...",
  "timestamp": "2026-08-26T10:15:30Z",
  "details": [
    { "field": "lines[0].quantity", "issue": "requested 50, available 12" }
  ]
}
```

- **One** exception hierarchy rooted at `DomainException`, carrying an error code. The previous `Duplicate exception types` finding came from having none.
- Error codes are `MODULE.CONDITION`, part of the API contract, and never change meaning once published.
- Domain exceptions carry **no HTTP knowledge**. Mapping code → status lives in a single `@RestControllerAdvice`.
- Correlation ID accepted from the caller or generated, and propagated into logs, traces, events and the audit log.

| Status | Used for |
|---|---|
| 400 | Validation failure |
| 401 / 403 | Unauthenticated / permission or scope denied |
| 404 | Not found, **or** outside the caller's scope — do not leak existence |
| 409 | Business rule violation, version conflict, idempotency key reuse with a different body |
| 422 | Well-formed but unprocessable (e.g. posting into a closed period) |
| 500 | Unexpected — logged with full detail server-side, opaque to the client |

Returning 404 rather than 403 for out-of-scope entities is deliberate: a 403 confirms the record exists, which is an information leak across locations.

---

## 14. Concurrency and consistency

The brief asks "what happens if two users do this simultaneously" for every critical operation. Answers, not principles.

### 14.1 Baseline

`READ COMMITTED` (the Postgres default) plus explicit locking, rather than `SERIALIZABLE` globally. `SERIALIZABLE` moves the problem to serialization failures under load and needs retry handling anyway — and retries are only safe when commands are idempotent, which §13.2 already provides.

### 14.2 Per-operation analysis

| Operation | Race | Mechanism | Loser sees |
|---|---|---|---|
| Two deliveries issue the last unit | Both read on-hand 1, both write 0 | `@Version` on `stock_balance`; escalate to `SELECT FOR UPDATE` on hot SKUs, rows locked in `product_id` order to prevent deadlock | `409` insufficient stock, after one bounded retry |
| Two payments applied to one invoice | Double settlement | `Idempotency-Key` + `@Version` on the invoice + append-only ledger | `409` |
| Two documents take the same number | Duplicate invoice number — potentially a legal problem | §14.3 | Waits, then gets the next number |
| Posting into a period being closed | Entry lands in a closed period | Period status read and row-locked inside the posting transaction | `422` period closed |
| Concurrent edits to the same product | Lost update | `@Version` | `409` version conflict |
| Reservation vs. adjustment on the same balance | Lost update between the hold and the loss | Both take the same `stock_balance` row lock | Serialised; *amended 2026-09-26 (plan 17):* the loss is always recorded — `409` only for a new hold that no longer fits |

### 14.3 Document numbering

Per `(scope_id, series, fiscal_year_id)` counter row, incremented under `SELECT ... FOR UPDATE` **inside** the document transaction.

**Consequence, stated plainly: this serialises document creation within a series.** For a single business's invoice volume that is entirely acceptable — but it is a deliberate trade, not an oversight, and it exists because gapless numbering is a statutory requirement in some tax regimes.

If Q-1 establishes that gaps are permissible under Bangladesh VAT rules, switch to a Postgres sequence and the serialisation disappears. The schema supports both; the strategy is a configuration choice per series.

### 14.4 Consistency boundaries

| Data | Consistency | Why |
|---|---|---|
| Stock balance vs. stock ledger | **Strong** — same transaction | Overselling is unacceptable |
| Journal vs. source document | **Strong** — same transaction | Books must not lag reality |
| Reservation vs. availability | **Strong** | Same reason as stock |
| Audit log | Eventual | Recording lag is harmless |
| Read models and reports | Eventual | Definitional |
| Notifications | Eventual, at-least-once | Harmless if duplicated |

---

## 15. Security architecture

| Area | Decision |
|---|---|
| Authentication | JWT bearer tokens. Short-lived access token (15 min) + rotating refresh token stored server-side and revocable. |
| Password storage | BCrypt (cost ≥ 12) or Argon2id. Never MD5, SHA, or anything unsalted. |
| Secrets | Environment variables only. **No hardcoded fallback signing secret.** A default secret committed to source is a published secret. Absent secret = refuse to start, loudly. |
| Authorization | §12 — permission **and** scope, at the application service boundary |
| Input validation | Bean Validation at the boundary; aggregates re-validate their own invariants and do not trust callers |
| SQL injection | Parameterised queries only. Sorting and filtering via allow-list, never string concatenation into JPQL or native SQL. |
| Rate limiting | Per-user and per-IP on authentication endpoints at minimum. Bucket4j in-memory is sufficient for a single instance. |
| CORS | Explicit origin allow-list from configuration. Never `*`. |
| CSRF | Not applicable to a stateless bearer-token API; if cookie auth is ever added, it becomes applicable immediately. |
| Transport | TLS terminated at the reverse proxy. HSTS. |
| Error leakage | Already configured — `include-message: never`, `include-stacktrace: never` |
| Actuator | Already minimal — `health,info`. Keep it that way; never expose `env`, `beans` or `heapdump`. |
| Audit | Every authentication event, permission denial, financial posting and stock adjustment lands in `audit_log` |
| Dependency scanning | OWASP Dependency-Check or `mvn versions:display-dependency-updates` in CI |
| `.env` | Confirm `.gitignore` covers it; confirm no secret ever entered git history |

---

## 16. Observability

| Concern | Implementation |
|---|---|
| Logging | Structured JSON. Correlation ID and user ID on every line via MDC. `com.oakebase` at DEBUG in dev, INFO in production. **Never log** money amounts tied to identifiable partners at DEBUG, credentials, or tokens. |
| Tracing | OpenTelemetry via `micrometer-tracing-bridge-otel`. Automatic spans for HTTP and JDBC; explicit spans around posting operations, which are the ones worth seeing. |
| Metrics | Micrometer. Business metrics matter more than JVM metrics here: documents posted per hour, failed postings, reservation expiry sweeps, ledger reconciliation drift, idempotency replays. |
| Correlation | Accepted from `X-Correlation-Id` or generated; propagated to logs, traces, events, audit log and error responses |
| Health | Actuator `health` with a database indicator. Readiness and liveness distinguished for future k8s. |
| Alerting | Minimum set: **reconciliation drift ≠ 0**, unposted document backlog, failed event publications, authentication failure spike |

Reconciliation drift is the alert that matters most. If the stock ledger and stock balances ever disagree, everything downstream is wrong, and that must page a human rather than appear in a report.

---

## 17. Testing architecture

Under a solo, one-month budget, tests must be chosen ruthlessly: **the ones that protect the ledgers and the boundaries, at the expense of coverage percentage.** Coverage is not a goal; the nine tests below are.

| Level | Scope | Tooling |
|---|---|---|
| Unit | Aggregate invariants — balancing, state transitions, valuation arithmetic | Plain JUnit, no Spring |
| Boundary | Module dependency rules | ArchUnit — our own rules, written once |
| Integration | Repositories, constraints, locking, revoked grants | Testcontainers + real Postgres 18 |
| API | Controller → service → DB round trip | `@SpringBootTest` + MockMvc + Testcontainers |
| End-to-end | Full purchase→sale cycle with ledger assertions | Testcontainers |

### The nine tests that must exist

1. **Boundary violation fails the build** — a module importing another's `internal/` package
2. **Ledger reconciliation** — replay all `stock_movement` rows; assert equality with every `stock_balance`
3. **Trial balance** — Σ all journal lines is exactly zero after a full purchase→sale cycle
4. **Concurrency** — two parallel deliveries for the last unit: one succeeds, one fails with a domain error, on-hand never goes negative
5. **Idempotency** — the same key replayed returns the stored response and creates no second document or ledger entry
6. **Authorization negative** — a user scoped to location A cannot read or mutate location B's documents by direct id
7. **Immutability** — `UPDATE` or `DELETE` on a journal or stock-movement row fails at the database
8. **Period close** — posting into a closed fiscal period is rejected
9. **End-to-end** — create product → PO → GRN → supplier invoice → pay → SO → deliver → invoice → receive; assert stock, AR, AP and trial balance all correct

Tests 2, 3, 4 and 7 are the ones that make this architecture real rather than aspirational. If time runs short, they are the last things to cut, not the first.

---

## 18. CI/CD and configuration

### 18.1 Pipeline

```
git push
   ↓
mvn verify   →  compile · unit · boundary · integration (Testcontainers) · API
   ↓
dependency + secret scan
   ↓
docker build
   ↓
deploy (single container; compose or a host runtime)
```

`mvn verify` must fail on a boundary violation exactly as it fails on a broken test. That equivalence is what keeps the architecture from eroding under deadline pressure.

### 18.2 Configuration

| Environment | Database | Schema | Notes |
|---|---|---|---|
| `local` | Testcontainers or compose | Flyway migrate | DEBUG logging |
| `test` | Testcontainers | Flyway migrate | Ephemeral |
| `prod` | Managed Postgres | Flyway migrate on startup; `ddl-auto: validate` | INFO logging, secrets from environment |

Rules: no secret in any committed file; `.env.example` documents every variable with placeholder values; `ddl-auto` stays `validate` permanently; migrations are forward-only and backward-compatible (expand → migrate → contract) so a rollback of the application does not require a rollback of the schema.

---

## 19. Governance rules

Rules 1–8 are the brief's, retained. Rules 9–16 are added from the failure analysis in §2.2. Each names the mechanism that enforces it, because a rule without a mechanism is a preference.

| # | Rule | Enforced by |
|---|---|---|
| 1 | A module may not access another module's tables | Schema separation + code review |
| 2 | Domain logic may not depend on web or messaging infrastructure | ArchUnit |
| 3 | Controllers contain no business logic | Review + no `@Transactional` outside `internal/service` |
| 4 | Modules communicate only through published `api/` packages | ArchUnit |
| 5 | Cross-module transactions must be justified; only the document→ledger postings in §10 qualify | Review + ADR |
| 6 | Event handlers must be idempotent | Review + test |
| 7 | Financial and inventory records are never silently mutated | `REVOKE UPDATE, DELETE` |
| 8 | Every new module declares its owned data and dependencies before any code | ADR |
| 9 | **A balance is never a stored field on a master-data entity** | Review — §4.3 |
| 10 | **An event may not be the mechanism enforcing an invariant** | Review — §10.3 |
| 11 | Every state-changing endpoint accepts `Idempotency-Key` | Test |
| 12 | Every mutable aggregate root carries `@Version` | ArchUnit |
| 13 | Money is `BigDecimal`/`NUMERIC`, never `double` | ArchUnit |
| 14 | Entities are never exposed by controllers; DTOs are records | ArchUnit |
| 15 | Authorization checks permission **and** scope, at the service boundary | Test 6 in §17 |
| 16 | All schema changes go through Flyway; `ddl-auto` never leaves `validate` | Config + review |

---

## 20. Implementation roadmap

Six phases. The brief's ten-phase, eleven-module plan is not achievable solo in a month; this is the cut, with the accounting phase moved from position seven to position four for the reason given in §1.4.

| Phase | Content | Exit criterion |
|---|---|---|
| **0 — Foundation** | Flyway baseline · module skeleton · **boundary test** · error model · idempotency · JWT auth · audit log · document sequences · observability · CI · Testcontainers harness | Boundary test fails on a deliberate violation |
| **1 — Identity + Organization** | Users, roles, permissions, scope assignments · organization → org unit → location | Test 6 (§17) passes |
| **2 — Catalog + Partner** | Product, category, UoM + conversions, tax code, price · partner with customer/supplier roles · batch master | Master data CRUD with scope enforcement |
| **3 — Inventory + Accounting** | Stock ledger, balances, reservations, adjustments, transfers, batch/expiry, valuation · chart of accounts, fiscal periods, journal, posting engine, AR/AP | **Tests 2, 3, 4, 7 pass** |
| **4 — Purchasing** | PO → GRN → supplier invoice → payment, with postings | Purchase cycle end-to-end, trial balance zero |
| **5 — Sales** | SO → delivery → invoice → receipt, with reservation, credit check and postings | Test 9 passes |

Phases 3 and 4 are the ones that must not be rushed. If the schedule slips, **slip Sales into a fifth week**; do not slip the ledger tests. The whole argument of this document is that a ledger without those tests is a ledger-shaped object — which is worse than no ledger at all, because people trust it.

### Deferred, deliberately

Production / BOM / work orders · quotations and purchase requisitions as mandatory steps · configurable workflow engine · multi-currency · returns and credit notes · reporting and BI · external integrations · FEFO automatic picking · serial number tracking · landed cost · bin-level locations · cost centres · budgets · financial statements.

**Production is the test of this architecture, and it is worth stating what makes it cheap later:** a work order is a source document producing signed stock movements — raw materials out, finished goods in — through Inventory's existing published API. Inventory never learns that manufacturing exists. If adding Production later requires changing Inventory, this architecture failed, and §8.1 is the reason it should not.

---

## 21. Risk register

| # | Risk | Severity | Mitigation |
|---|---|---|---|
| R-1 | **Not shipping.** Architectural completeness competing with delivery. A design that reaches phase 3 and stalls is worth less than a good-enough one in a user's hands. | **Critical** | Timebox each phase. Every decision in this document carries a cost justification. The scope cut in §20 exists for this reason and no other. |
| R-2 | **One-month solo timeline.** 19-hour days do not make ERP correctness faster; they make review quality worse. | **Critical** | The nine tests in §17 substitute for the code review that a solo developer does not have. They are the schedule's protection, not its overhead. |
| R-3 | **Generalisation pressure.** Building for eight verticals while serving one. | **High** | Build the core generic, validate against the one real business, extract generality from customer two. Never design for the imagined third. |
| R-4 | **Accounting correctness.** Unforgiving, and the most expensive thing to fix late. | **High** | Ledger before documents; balance enforced twice (aggregate + DB); grants revoked; trial-balance test in CI |
| R-5 | **Ledger/balance drift.** Derived state silently diverging. | **High** | Reconciliation test in CI; scheduled reconciliation in production; drift alerts to a human |
| R-6 | **Boot 4 / Java 25 ecosystem lag.** ArchUnit, Springdoc and similar may trail. | **Low** | Reduced by owning the module model: no framework sits between the architecture and the Boot version. Spike each remaining library in Phase 0 before it becomes load-bearing. |
| R-7 | **Bangladesh VAT compliance unknown** (Q-1). | **Medium** | Confirm with an accountant before invoicing goes live. Design supports either numbering strategy. |
| R-8 | **Gapless numbering serialises writes.** | **Low** | Volume is small; switchable to sequences per series if Q-1 permits |
| R-9 | **Documentation drift.** 19 markdown documents existed and were deleted as unmaintained. | **Medium** | This document plus dated, immutable ADRs. Module docs generated from code. Nothing hand-maintained that a tool can produce. |

R-1 and R-2 decide whether this project exists in a year. R-3 through R-9 are engineering problems with known solutions.

---

## 22. ADR list

Short, dated, immutable. Superseded rather than edited.

| ADR | Decision | Section |
|---|---|---|
| 001 | Modular monolith as terminal architecture; extraction not a design goal | §3.3 |
| 002 | Single-tenant deployment; no `tenant_id`, no RLS | §1.3 |
| 003 | Organization, org units and locations (plan 25; was branch / warehouse) | §4 |
| 004 | Shallow layering; rich JPA aggregates; no separate domain model | §3.2 |
| 005 | Two-package module shape (`api/` + `internal/`); schema per module; boundaries owned by us and asserted with ArchUnit | §6, §7.1 |
| 006 | Sync for invariants, async for side effects | §10.3, §11.1 |
| 007 | Own outbox table + scheduled poller; no modularity framework, no broker | §11.2 |
| 008 | Stock ledger as source of truth; balances derived; reservations separate | §8.1–8.3 |
| 009 | Moving weighted average valuation; no valuation-method enum | §8.5 |
| 010 | Batch and expiry in the ledger grain from V1 | §8.4 |
| 011 | Full double-entry in V1; journal append-only; postings synchronous | §9.2, §9.3 |
| 012 | AR/AP as journal lines tagged with partner, not separate tables | §9.5 |
| 013 | Partner context with roles; balances owned by Accounting | §4.3 |
| 014 | UUIDv7 keys; `NUMERIC` money and quantity precision | §7.2 |
| 015 | Error model, error codes, mandatory idempotency | §13 |
| 016 | RBAC: permission × scope, enforced at the service boundary | §12 |
| 017 | Three mutability classes; append-only enforced by revoked grants | §7.5 |
| 018 | Concurrency strategy per critical operation; document numbering | §14 |
| 019 | Fiscal year July–June, configurable; VAT as tax code, not an engine | §9.4, §9.7 |
| 020 | The nine mandatory tests | §17 |

---

## Appendix A — Reading order for implementation

§19 (governance) and §17 (tests) first — they are the constraints everything else operates under.
Then §7 (data), §8 (inventory), §9 (accounting) — the spine.
Then §10 (flows), §12 (authorization), §13 (API) — the surface.
§20 is the schedule.

## Appendix B — Where this document is wrong

Written to be argued with. The decisions most likely to need revisiting:

- **Shallow layering (§3.2)** — if the domain proves more complex than expected, extracting pure domain models from rich JPA aggregates is the escape hatch. Mechanical, but real work.
- **Moving-average valuation (§8.5)** — if the business or the NBR requires FIFO, cost layers must be added. The movement schema supports it; the valuation code doubles.
- **Synchronous ledger posting (§11.1)** — if posting ever becomes a measured bottleneck, it can move behind the outbox. Only with the reconciliation guarantees of §8.2 already proven in production, never before.
- **Gapless numbering (§14.3)** — pending Q-1.
- **No in-transit state for transfers (§8.6)** — the system in-transit location (built in plan 23) covers it if real transit time must be modelled.
