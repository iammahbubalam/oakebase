# Plan 42 - Configuration platform: settings, feature switches and generated admin, so a business is configured, not modified

Status: **PROPOSED 2026-10-21 - stop for the owner's approval; no production code, test or migration is written.** Origin: the owner asked that "everything be properly modular and fully customisable" - the close policy, the reports, the dates, the thresholds. This plan is the foundation that lets plans 40 (analytics) and 41 (financial foundations) be customised **by the business, from the screen, without a code change**, and it is meant to be built **before** them because both read from it.

> **Slice C0 BUILT 2026-10-21 (uncommitted at the time of writing).** `platform/api/settings` (types, definitions, catalogs, read API `Settings`), `platform.setting_value` (migration `V20`, every row names its `organization_id`), `SettingsService` + `SettingsResolver`, `GET /settings`, `PUT` / `DELETE /settings/{key}`, the three calendar settings declared by `organization`, the generated `docs/core/api/settings-catalog.md`. Differences from the design below: (1) the separate `GET /settings/catalog` endpoint is merged into `GET /settings` (each item carries its full definition and is filtered by what the caller may read); (2) `ScopeHierarchy` gained `exists(ScopeRef)`, so a setting can never be stored for an organization or place that does not exist; (3) **one refusal** (`COMMON.SETTING_NOT_FOUND`, one message) for an unknown key, an unknown or foreign place and a missing read permission, and a list with nothing readable is a 404 - the first draft leaked which ids exist; (4) versions are drawn from one sequence on every write (opaque, never reused) because a per-row counter let a stale quote overwrite a value saved after a revert; (5) **no in-process cache yet** - reads are one hierarchy lookup and one narrowed query (at most two statements), so the invalidated cache the design below describes is deferred until a measured need; (6) history, diff and profile export/import (C3) and feature switches (C1) are not built yet. Tests: `SettingTypeTest`, `SettingsRegistryTest`, `SettingsIT` (24, including two organizations holding independent values, a branch overriding its organization, ten refusals that are indistinguishable, and barrier-synchronised races), `SettingsRegistrationIT`, `SettingsCatalogTest`; 20 mutation checks caught, including every one the audit reported as surviving. Contract thread B-019.

> **Re-cut by `docs/core/architecture/04-universal-engines.md` (2026-10-21, proposed).** The features below stay; *how* they are built changes: each is a configuration of one of nine engines (document kernel, posting engine, open items, rules / expressions, approvals, recurrence, controls, query / layout, catalogs) instead of its own table, service and posting code. Section 4 of that document maps every item of this plan to its engine.

---

## 1. What "modular" and "customisable" mean here (and what they do not)

CLAUDE.md already states the principle: *"One deployment per business, configured not modified."* Every business that runs Oakebase will differ - when the week starts, how many days of grace before a month must be closed, whether expenses above a limit need approval, how many days before expiry counts as "near", what the owner calls a "region". Those differences must be **data an administrator edits**, never a fork of the code.

**Modular, concretely.** The code is already modular in the way that matters: modules are separate packages with a build-enforced boundary (`ModuleBoundaryTest`), and they plug into the platform through **inverted contracts** that the platform collects at start-up - permissions (`PermissionCatalog`), scope nesting (`ScopeHierarchy`), vetoes (`platform/api/guard`), and now analytics `MetricPack`s (plan 40) and close checks (plan 41). This plan adds the next contract of the same kind: **settings and feature switches**. A module declares what can be configured; the platform stores, validates, audits, resolves and serves it. Adding a configurable behaviour is one declaration in the owning module. Nothing else is touched.

**Customisable, concretely.** Four levels, from most to least common:

| Level | Examples | Mechanism |
|---|---|---|
| **Settings** (values) | week start, close grace days, approval threshold, near-expiry days | this plan |
| **Feature switches** (on / off, with dependencies) | budgets, expense approval, quarter close, second-approver close, alerts, forecasts | this plan |
| **Definitions in data** | roles, chart of accounts, statement layouts, report definitions, dashboards, segments, targets, calendar events, close check policy | plans 41, 40 (saved objects) |
| **Extension points in the data model** | `journal_line.dimensions`, `product.attributes` (both `jsonb` today) feeding *custom dimensions* in analytics | plan 40 S7 |

**Not configuration (by design):** invariants (balanced entries, append-only ledgers, no negative balance on master data), security rules (permission AND scope, rule 16), accounting identities, and anything that would let a setting weaken them. There is no scripting, no user-written code, no workflow engine (CLAUDE.md "Do not"). Runtime *plug-in* modules are not possible in a single deployable; a "disabled module" means a feature switch that hides it and rejects its endpoints, not removing code.

---

**Approvals later.** The owner runs purchasing without an approval chain today and may introduce one. The design already allows it without a workflow engine (CLAUDE.md: *"document state machines with configurable-optional steps"*): an approval is an **optional step of a document's own state machine** - a `PENDING_APPROVAL` state, a `*.APPROVE` permission (`PURCHASING.APPROVE` already exists), and a **threshold and an on / off switch that are settings and feature switches** (for example `purchasing.po.approval_threshold`, feature `purchasing.po_approval`). Plan 41's expense-voucher approval and the close's second approver are the first two instances and the template. Switching an approval on later changes nothing for documents already posted, and approvals belong to the department that owns the document (purchasing approves purchase orders; accounting is not in that chain unless the owner puts it there). A configurable multi-step, multi-approver chain would be its own plan, started from a concrete list of requirements.

## 2. Audit: what exists today

| # | Finding | Evidence |
|---|---|---|
| C-1 | **There is no business-settings mechanism.** All configuration is *deployment* configuration: `application.yaml` / environment variables (`oakebase.business-date.*`, `oakebase.security.*`), set by whoever deploys, requiring a restart. | `@ConfigurationProperties` / `@Value` uses in `platform`, `identity` |
| C-2 | **One table of per-place settings exists**, `inventory.location_setting` (`allow_negative_stock`), with its own endpoints - a one-off. | `V9`, `GET/PUT /inventory/locations/{id}/settings` |
| C-3 | **Business rules that should be settings are constants or global:** the back-date window (global), week and weekend (not modelled), near-expiry and dead-stock thresholds (not modelled), the standard chart (code), credit-control and tolerance numbers (not modelled). | grep; `StandardChart`, `BusinessDates` |
| C-4 | **No audit trail of configuration** because none can change at run time. | - |
| C-5 | The plans now written need many settings (plan 40: week, weekend, day start, thresholds, labels; plan 41: close policy, approval threshold, layouts). Without a shared mechanism each module would grow its own table, endpoints and screen - **N versions of the same feature.** | plans 40, 41 |

---

## 3. Design

### 3.1 Declaring a setting (`platform/api/settings`, a new contract package)

```java
public record SettingDefinition<T>(
    String key,                       // "accounting.close.grace_days"  (module.area.name, lower snake, stable forever)
    SettingType<T> type,              // BOOLEAN | INTEGER | DECIMAL | TEXT | ENUM<E> | TIME | DURATION | LIST<T> | MAP | JSON(schema)
    T defaultValue,
    Constraints constraints,          // min, max, pattern, allowed values, maxLength, nullable
    Set<ScopeType> scopes,            // ORGANIZATION | ORG_UNIT | LOCATION - where it may be set (finest wins)
    String label, String help,        // shown in the generated admin screen
    String group,                     // "Closing", "Expenses" - screen grouping
    Permission readPermission,        // a permission of the owning module, checked at the setting's scope
    Permission managePermission,
    Sensitivity sensitivity,          // NORMAL | FINANCIAL (value hidden from those who may not read finance)
    String since) {}                  // release it appeared in; the catalogue is documentation
```

Modules keep their definitions as typed constants (`AccountingSettings.CLOSE_GRACE_DAYS`) in `internal/settings/`, exactly as they keep `AccountingPermission`. A compile-time typed key means a misspelt key is a build error, not a runtime surprise. A `SettingsCatalogTest` generates **`docs/core/api/settings-catalog.md`** from the registry (as the error and permission catalogs are generated) and fails if two modules claim a key, a default violates its own constraints, or a definition lacks a label / help / permission.

### 3.2 Reading a setting

```java
int grace = settings.get(AccountingSettings.CLOSE_GRACE_DAYS, ScopeRef.organization(orgId));
```

Resolution is **most specific wins**: the location's value, else the nearest org unit up the chain, else the organization's, else the declared default - the same inheritance the permission grants use (`ScopeHierarchy`), so a branch can differ from its region and a region from the company. A change is visible to the next read (the in-process cache is invalidated on write; this is a single-instance deployment, and a short TTL covers restarts). Reading never touches the write path's locks.

### 3.3 Writing a setting

- `PUT /api/v1/settings/{key}` with `{ scopeType, scopeId, value }` and `If-Match` (master-data update rule); `DELETE` reverts to the inherited value.
- The platform validates against the definition (type, constraints, allowed scopes), checks `managePermission` **at that scope** (rule 12) and, because it is configuration of the business's own behaviour, applies the grant rules of plan 38: you cannot set a value you could not otherwise exercise.
- A module may add a **cross-field validator** (`SettingValidator`, another inverted contract) for rules a single definition cannot express ("quarter close cannot be required while month close is off").
- Every change writes an audit entry with before and after (`CONFIGURATION.SETTING_CHANGED`), including who and from which scope. Unknown keys and out-of-scope ids answer 404 with the same code (rule 16).
- **A setting never rewrites history.** It is read when an operation happens. A frozen close snapshot (plan 41) keeps the policy it was closed under. Settings that change reporting semantics (week start) change how *future queries bucket*, which is stated in the help text.

### 3.4 Feature switches

A feature is a boolean setting with two extras: it may **depend on** other features (`budgets` requires `statements`), and the platform enforces it.

- Services guard with `features.require(AccountingFeatures.BUDGETS, scope)`; a disabled feature answers `404 COMMON.FEATURE_DISABLED` ("this organization has not enabled budgets") - not a security refusal, an honest state.
- `GET /me` carries the enabled feature keys, so the web app hides menus and buttons without guessing; disabled features are also dropped from `GET /analytics/catalog` and the report library.
- Turning a feature **off** hides and blocks it; it never deletes data. Turning one **on** may require the owner to complete a setup the feature declares (a short checklist in the response).
- A `FeatureCatalogTest` proves every feature-guarded endpoint is documented, every dependency exists, and there is no cycle.

### 3.5 Storage

```sql
CREATE TABLE platform.setting_value (
    id              uuid PRIMARY KEY DEFAULT uuidv7(),
    organization_id uuid         NOT NULL,
    key             varchar(150) NOT NULL,
    scope_type      varchar(20)  NOT NULL,                 -- ORGANIZATION | ORG_UNIT | LOCATION
    scope_id        uuid         NOT NULL,
    value           jsonb        NOT NULL,                 -- validated against the definition on every write
    created_at timestamptz NOT NULL DEFAULT now(), created_by uuid,
    updated_at timestamptz NOT NULL DEFAULT now(), updated_by uuid,
    version bigint NOT NULL DEFAULT 0,
    CONSTRAINT setting_value_scope_valid CHECK (scope_type IN ('ORGANIZATION','ORG_UNIT','LOCATION')),
    CONSTRAINT setting_value_unique UNIQUE (organization_id, key, scope_type, scope_id)
);
CREATE INDEX setting_value_org_idx ON platform.setting_value (organization_id, key);
```

No cross-module foreign key (plain `uuid`s), forward-only migration, `@Version` on the entity. Rows exist **only for values that differ from the default**, so a new organization starts empty and a new setting needs no data migration. Effective-dated values (a threshold that changes on 1 January) are a later extension (decision D-C4); the audit log already answers "what was it on that date".

### 3.6 API and the generated admin screen

| Method | Path | Purpose |
|---|---|---|
| GET | `/settings/catalog?organizationId` | Every definition the caller may read or manage: key, type, constraints, default, scopes, label, help, group, whether they can change it |
| GET | `/settings?organizationId&scopeType&scopeId&group` | Effective values with their **source** (default, organization, org unit X, location Y) |
| PUT / DELETE | `/settings/{key}` | Set or revert, at a scope |
| GET | `/settings/{key}/history` | Who changed it, when, from what to what (from the audit log) |
| GET | `/settings/diff?organizationId` | Everything that differs from the defaults |
| GET / PUT | `/settings/profile` | **Export / import a configuration profile**: all non-default values as one JSON document (no secrets; schema-versioned), to copy a configuration to another organization or environment, or to restore it |
| GET / PUT | `/features`, `/features/{key}` | Feature switches with dependencies and setup checklists |

The web screen is **generated from the catalog** (a form per group, controls chosen by type), so a new setting appears in the admin screen the day its definition ships, with no frontend work. The frontend session owns the screen.

### 3.7 Permissions

No new permission family. Each definition names the module permission that reads and changes it (`ACCOUNTING.CLOSE_PERIOD` for close policy, `INVENTORY.SETTINGS_MANAGE` for stock thresholds - which already exists, `ORGANIZATION.MANAGE` for company-wide display settings). A person who may change the close policy is therefore the person who may close, which is how the business thinks of it. Granting those permissions stays under plan 38's rules.

---

## 4. The initial settings catalogue (what plans 40 and 41 need on day one; all editable by the owner)

| Key | Type / default | Scope | Used by |
|---|---|---|---|
| `organization.week.starts_on` | enum / `SATURDAY` | ORG | analytics periods, schedules |
| `organization.week.weekend_days` | list / `[FRIDAY]` | ORG | analytics, business-day KPIs |
| `organization.business_day.starts_at` | time / `00:00` | ORG | "today" in every report |
| `organization.display.number_grouping` | enum / `LAKH_CRORE` | ORG | web formatting (12,34,567) |
| `analytics.compare.default` | enum / `PREVIOUS_PERIOD` | ORG | overview, reports |
| `analytics.labels.org_unit_levels` | list of text / `[]` | ORG | what depth 1, 2 ... is called (Region, Branch) |
| `analytics.custom_dimensions` | json list / `[]` | ORG | tags from `jsonb` attributes (plan 40 S7) |
| `inventory.expiry.near_days` | list of int / `[3,7,14,30]` | ORG, LOCATION | expiry buckets, alerts |
| `inventory.dead_stock.days` | int / `90` | ORG | dead and slow stock |
| `inventory.stock.allow_negative` | bool / `false` | LOCATION | (later folds `location_setting` in) |
| `customer.churn.multiplier` | decimal / `2.0` | ORG | churn: no purchase in n x usual interval |
| `customer.churn.min_days` | int / `30` | ORG | |
| `sales.delivery.on_time_grace_minutes` | int / `0` | ORG | on-time delivery KPI |
| `sales.invoice.default_payment_terms_days` | int / `0` | ORG | when a customer has none |
| `purchasing.match.price_tolerance_pct` | decimal / `2.0` | ORG | three-way match exceptions |
| `accounting.close.enforce_order` | bool / `true` | ORG | a month cannot close before the previous one |
| `accounting.close.quarter_required` | bool / `false` | ORG | year close needs the four quarters closed |
| `accounting.close.reopen_policy` | enum / `LATEST_ONLY` (or `ANY_WITH_STALE_FLAG`) | ORG | |
| `accounting.close.require_second_approver` | bool / `false` | ORG | maker-checker on closing |
| `accounting.close.grace_days` | int / `5` | ORG | days after period end before "overdue" |
| `accounting.close.auto_create_next_year` | bool / `true` | ORG | |
| `accounting.close.check.<checkKey>` | enum `BLOCKER` / `WARNING` / `OFF` | ORG | one per close check (generated from the check registry) |
| `accounting.close.pack.month` / `.quarter` / `.year` | list of report keys | ORG | what a close pack contains |
| `accounting.expense.approval_threshold` | decimal, nullable / `null` | ORG | vouchers at or above need approval |
| `accounting.statements.default_layout.income` / `.balance` / `.cashflow` | layout id | ORG | which layout opens by default |
| Features: `accounting.budgets`, `accounting.expense_approval`, `accounting.recurring_costs`, `accounting.till_sessions`, `accounting.quarter_close`, `accounting.second_approver`, `analytics.alerts`, `analytics.forecast`, `analytics.exports`, `sales.recurring_orders` | bool / on, except approval and second approver | ORG | menus, endpoints |

This list is a starting point: each later feature adds its own definitions.

## 5. Slices

| Slice | Content | Est. |
|---|---|---|
| **C0** | `platform/api/settings` contract, registry, resolution with inheritance, `platform.setting_value`, validation, audit, cache, `GET /settings/catalog`, `GET/PUT/DELETE /settings`, history, diff; `SettingsCatalogTest` and the generated catalog | 3 d |
| **C1** | Feature switches: definitions with dependencies, `features.require`, `COMMON.FEATURE_DISABLED`, `GET /me` features, `FeatureCatalogTest` | 1 d |
| **C2** | First consumers: `organization.*` week, weekend, day start; the analytics and accounting definitions of section 4 (read by the code as it is built); folding `inventory.location_setting` into `inventory.stock.allow_negative` is **proposed, not done here** (a data move on a live table) | 1.5 d |
| **C3** | Configuration profile export / import (with dry-run diff), settings history endpoint hardening | 1 d |

About **6-7 working days**, and the first three come **before** analytics S0 and financial F8.

## 6. Tests (and the ten)

- Resolution: location overrides org unit overrides organization overrides default; removing an override falls back; scope not allowed by the definition is refused; reading at a scope outside the caller's reach is `404` (touches test 6).
- Validation: every type and constraint, including list and JSON; cross-field validators; a value that would violate a definition's own constraints cannot be stored, and a stored value that a newer definition no longer accepts is reported by the catalog test and read as the default with a warning (never a crash).
- Concurrency: two administrators changing the same key - `If-Match` stops the lost update; two organizations never see each other's values.
- Audit: every change has before and after and the acting user; the profile import is atomic (all or nothing) and audited.
- Registry lint: unique keys, labels and help present, permissions exist, defaults valid, feature dependency graph acyclic.
- The generated settings catalogue is current (`SettingsCatalogTest`).
- Idempotency (test 5): profile import and feature toggles are safe to retry.

## 7. How the owner verifies it by hand

1. `GET /api/v1/settings/catalog?organizationId=$ORG` - the groups and settings of section 4 appear with help text.
2. `PUT /api/v1/settings/organization.week.starts_on` with `SUNDAY` at organization scope; `GET /api/v1/analytics/periods/resolve?preset=THIS_WEEK` (after plan 40 S1) now starts on Sunday. Delete the override and it returns to Saturday.
3. Set `inventory.expiry.near_days` to `[2,5]` for one location only; the expiry buckets of that location change, the others do not.
4. Turn a feature off: its endpoints answer `404 COMMON.FEATURE_DISABLED`, `GET /me` no longer lists it, the data is untouched; turn it on again and everything is back.
5. `GET /api/v1/settings/{key}/history` shows who changed what and when; `GET /api/v1/settings/profile` downloads the whole configuration as one small file - the thing to keep with the backups.

## 8. Risks

| Risk | Mitigation |
|---|---|
| Setting sprawl - hundreds of knobs nobody understands | Every setting needs a label, help text and a default that works; the generated screen groups them; `diff` shows only what was changed; a setting is added only when a real business difference exists, reviewed in the plan that needs it. |
| A setting weakens a safety rule | Invariants and security are not settable (section 1); constraints bound every value; plan 38's grant rules apply to who may change it; mutation tests on the guards. |
| Misconfiguration breaks reports silently | Validation on write; help states what changes; audit and history; profile export for rollback; reading falls back to the default rather than failing. |
| Performance of resolution on hot paths | In-process cache keyed by organization and invalidated on write; resolution is a map lookup up a short chain; benchmarked in C0. |
| Two sources of truth (yaml vs database) | Section 1 draws the line: **deployment configuration** (secrets, ports, pool sizes, rate limits, the global back-date window) stays in environment / yaml; **business settings** live here. A setting that exists in both is documented as an override (database wins within bounds the deployment sets). |
| Settings and `location_setting` diverge | One existing table, one planned fold-in; until then `inventory.stock.allow_negative` is not defined, so there is no duplicate. |

## 9. Deviations to record on approval

1. **A new contract package `platform/api/settings`** and a new platform table `platform.setting_value`.
2. **Business configuration becomes data** (previously only deployment configuration existed) - the practical meaning of "configured, not modified".
3. **A feature-switch concept** with the new error code `COMMON.FEATURE_DISABLED`.
4. Two generated documents (`settings-catalog.md`, feature list).

## 10. Decisions for the owner (defaults; "go" accepts all)

| # | Decision | Default |
|---|---|---|
| D-C1 | Build the configuration platform first, before analytics and the close work | **yes** |
| D-C2 | Business settings in the database, deployment settings stay in environment / yaml | **yes** |
| D-C3 | **Custom fields** on customers, products, documents (user-defined extra columns with validation and screens) are **not** part of this plan; analytics custom dimensions over the existing `jsonb` tags cover reporting needs. Say if you want a custom-fields plan; it is a feature of its own (storage, validation, API, forms, search, reports) | **not now** |
| D-C4 | Effective-dated settings (a value valid from a date) | **later**; the audit history is enough for now |
| D-C5 | Week starts Saturday and weekend is Friday by default (the owner can change both on screen) | **yes** |
| D-C6 | Fold `inventory.location_setting` into the new mechanism | **later**, as its own small migration |
| D-C7 | Settings screen generated from the catalog by the frontend | **yes** (the frontend presents its design first) |
| D-C8 | Approvals are optional steps in each document's state machine, switched on by settings and feature switches; no generic workflow engine now | **yes** |
