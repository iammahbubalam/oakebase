# Backlog

Small stuff. Corner cases, missing test coverage, rough edges, things that are genuinely fine to
leave for later, and things that can't be fixed yet because they need a module that doesn't exist.

**Not this file:** phase status, decisions made and why, what's done — that's `docs/core/PROGRESS.md`.
This file is the opposite: things *not* done, deliberately left for later, with enough context to
pick back up without re-deriving it. Nothing here is a safety or data-integrity risk — anything
that was got fixed immediately (see `PROGRESS.md`'s decision log for the identity/organization
CRITICAL and HIGH fixes, 2026-09-06).

When an item is fixed, delete it from here — this is a to-do list, not a history.

---

## Deferred phases (owner, 2026-09-26)

Whole phases, not small items — parked here on purpose so V1 goes to the frontend first. Neither is
cancelled; each needs its own plan (`docs/core/plans/NN-*.md`) and approval before any code.

- [ ] **Phase 6 — Manufacturing** (was "V1.1", scheduled straight after V1). Turning raw material
  into finished goods with the cost carried through — e.g. 100 kg raw milk → some yield of ghee,
  the ghee's booked cost = the milk's moving-average cost + recorded processing cost. Needs:
  `bill_of_material` (input → output with yield), `work_order` with its own state machine (like
  `purchase_order`/`sales_order`), one-transaction posting that consumes inputs and produces outputs
  (a new concurrency-sensitive stock path — lock in `(productId, batchId)` order, `StockLedger.post`'s
  own rule), and cost attribution. Exit criterion not yet defined — write it with the plan. PROGRESS
  keeps the phase outline; nothing is designed yet. **Why parked:** the owner wants the frontend
  working on V1 first; manufacturing adds a new module, not a fix.
- [ ] **VAT** (spec Q-1, already deferred to v2 on 2026-09-21). Every sales invoice posts net-only
  in V1 (no `VAT_OUTPUT` line); purchasing already records input VAT for BIN-holding suppliers.
  Research is done: `docs/core/research/vat-tax-architecture.md` — no separate module, redesign
  `catalog.tax_code` (dated rate versions; exempt / zero-rated / out-of-scope), Mushak 6.3 invoice
  fields and gapless numbering. **Blocked on an accountant** confirming the legal figures the research
  flags ⚠️ (registration threshold, Turnover Tax rate, processed-dairy treatment) — do not build from
  the research alone. **Why parked:** the business isn't charging VAT now.
- [ ] **Plan B — a `PLATFORM` scope: the super admin sits above the organizations** (owner,
  2026-10-20; plan 38 finding A6). Full plan, ready to approve: `docs/core/plans/39-platform-scope.md`.
  **Why:** the super admin's *power* is platform-wide but its *record* is an account inside one
  organization (`account.organization_id NOT NULL`, `SUPER_ADMIN` granted at `ORGANIZATION(Acme Dairy)`),
  so an organization-level change can reach it and the guide needs a special case. Plan 38 Phase A
  (built 2026-10-20: rules R5/R6 — administer only what you dominate; super admins invisible to
  non-super-admins) already makes that safe, so this is the **model fix, not an open hole**.
  **What:** `ScopeType.PLATFORM` (one fixed id) containing every organization; a *platform account* =
  `organization_id NULL`, holding `SUPER_ADMIN` at `PLATFORM` only; bootstrap creates the owner that
  way; the bypass requires the `PLATFORM` assignment. **Schema:** `V20` widen the scope CHECK, `V21`
  `DROP NOT NULL`, `V22` move the existing super admin (one concern per file, forward-only).
  **Safety:** two releases — *expand* (schema + tolerant code, no data moves, rolls back freely),
  then *move* (data + bypass tightening; its rollback is the pre-release backup, rehearsed on a
  restored copy first), because migrations cannot roll back and the old image cannot load a platform
  account. **Slices:** B0 re-verify the facts (no code) · B1 expand · B2 platform accounts + rules ·
  B3 web (`CONTRACT` thread; first time a user has no home organization — one Playwright flow) ·
  B4 move production · B5 powers (archive an organization and edit the global units / tax codes become
  super-admin only — closes plan 38 A7/A8). **Decisions with defaults** (plan 39 §5.6, §12): no other
  platform roles; usernames stay unique platform-wide (A9 accepted); platform admins page can wait.
  **Size:** about 2–3 days with the web side, plus the rehearsal. **Trigger to schedule it:** before
  a second organization gets real users, or before a second super admin is created — whichever is
  first (the more people live next to the super admin's record, the more the model matters).
  **Why parked:** the owner chose Phase A first and this "later" (2026-10-20).
- [ ] **Finance (planning) - the forward-looking half of "Finance & Accounting"** (owner, 2026-10-21: "I don't
  want to plan the finance now; keep it in the backlog"). The *recording* half (vouchers, receipts and payments,
  shareholder accounts, statements, close, aging, cheques, returns) stays in plans 41 and 43; this entry is the
  *planning* half, to get its own plan when picked up:
  **(1) Budgets** - design already written in plan 41 F6 (versions, import / copy / spread, approve and freeze,
  per account × period × place) and the budget-vs-actual KPIs FN-032, FN-033, FN-034, BU-004, RP-F09.
  **(2) Cash forecast and runway** - 13-week cash forecast from due dates (plan 43 X3), recurring costs (plan 41 F3)
  and payment behaviour (catalogue AN-014, FN-023, FN-027, OV-17).
  **(3) Rolling forecasts and what-if** (AN-009 at the finance level, AN-012).
  **(4) Bank loans and treasury** - a loans register with instalment (EMI) schedules and the principal / interest
  split, overdraft limits, interest on shareholder loans (study RP-06, CB-08); deposits and investments.
  **(5) Budget control** - warn or block spending above budget (study BP-02).
  **Depends on:** plans 41 (statements, recurring costs) and 43 (open items, due dates) being built; analytics
  (plan 40) shows the results. **Not needed for:** correct books, the owner's overview screen, or month-end close.

## Roadmap decision (owner, 2026-10-21) - what is built now, what waits

**Built now:** plans **40** (analytics), **41** (finance & accounting foundations), **42** (configuration
platform) and **43** (finance-core flexibility), in the order of plan 43 section 6. Engines of
`docs/core/architecture/04-universal-engines.md` are built **only as far as these four plans need them**
(E1-E9, each grown with its first real user). Owner's words: "implement 40 to 43; only the universal
engines these modules need; don't overthink; record the rest, we will do it later."

**Waiting here (recorded, not planned for now):**
- [ ] **Operations safety**: nightly off-site encrypted backups and a restore drill (plan 37 P4), and finding out
  why the production database volume disappeared before the 2026-10-20 release (`deploy` job log: "no database
  running yet - first deploy, no backup"; volume created 23:19:56Z). Owner: not now.
- [ ] **Business-model question**: Oakebase for one business per installation, or SaaS for many companies on one
  server (the one decision that would change the foundation - CLAUDE.md excludes multi-tenancy today).
- [ ] **Operations engines E10-E16** (architecture 04): pricing and discounts (price groups - the stored but unused
  customer price category - quantity breaks, promotions, milk priced by fat / SNF), units and measures (pack
  hierarchy, reporting units), stock rules (FIFO / manual picking, min / max, replenishment, count schedules),
  events and notifications (outbox drainer, in-app / SMS / email), data exchange (import / export for every list),
  files and attachments, document output (printed invoices, challans, 80 mm receipts, Mushak forms).
- [ ] **Shared contact component** (customer and supplier addresses / contacts written once) and **returnable
  containers** as quantity balances per customer (crates, cans).
- [ ] **Operations corner cases** of `docs/core/research/erp-corner-cases-operations.md` not covered by plans 40-43:
  category tree, van sales end-of-day, routes, proof of delivery, credit-hold override, quotations, salesperson and
  commission, offline counter sale, farmer collection screen and settlement cycles, purchase requisitions,
  receiving quality checks, supplier price lists, bins, serial numbers, transfer gaps R1-R9, cycle-count schedules,
  customer hierarchy (bill-to / ship-to), CRM tasks and campaigns, supplier portal, field-level security, MFA, API
  keys for integrations, delegation, Bangla UI, global search, webhooks / e-commerce / gateway integrations.
- [ ] **Accounting corner cases marked LATER** in `docs/core/research/erp-corner-cases.md`: inventory value-only
  write-down, short / long first fiscal year, contra settlement (same company is customer and supplier),
  intercompany and consolidation, loans register with EMI and interest, fixed-asset register, bank reconciliation,
  landed cost, multi-currency and letters of credit, payroll, VAT engine and Mushak returns, pro-forma invoices,
  dated price lists, dunning messages, attachments.
- [ ] **Migrating the existing 38 document services and the remaining posting sites onto the engines** - gradually,
  each when it is touched for another reason, behind a golden journal test (architecture 04 section 6).
- Already parked above: plan 39 (platform scope), finance planning (budgets, cash forecast, loans / treasury),
  Phase 6 manufacturing, VAT.

## inventory

- [x] ~~**P0 — stock adjustments never post to the general ledger**~~ Done by core plan 26 (`inventory/internal/service/StockJournal.java` posts every adjustment and transit loss). Entry kept one round so the stale claim is visibly closed (found by the operations corner-case audit, 2026-10-21); delete it next time this file is edited.
- [ ] Transfer gaps R1–R9 (plan 24 §3.4): send-back from transit, partial receipts, oldest-batch-first at dispatch,
  shipment details, late-on-the-road view, loss reasons, per-shipment cost, request-time hold, notifications.
- [ ] Per-place minimum/maximum stock and a replenishment list; a stock-count document; an expiry report across
  products (plan 24 §5.2). `catalog.product.reorder_point` is one company-wide number with no reader.
- [ ] **No alert when on-hand drops below what's reserved** (plan 17). A loss or a receipt reversal
  may leave a row holding more than it has; today the order only finds out when its delivery is
  refused with `INVENTORY.INSUFFICIENT_STOCK`. A report ("orders whose hold is no longer covered")
  or a notification is the fix — design it with the frontend, since that is where someone would see
  it. When several orders hold a short row, whoever delivers first gets their full hold; the next
  absorbs the whole shortfall.
- [ ] `INVENTORY.INSUFFICIENT_STOCK` details carry `onHand/reserved/available/requested` but no
  `productId`/`batchId`, so on a multi-line delivery the caller can't tell which line was short
  (module-auditor, plan 17 fix round). Adding two detail keys is cheap; the frontend will want it.

## identity

- [ ] `DELETE /users/{accountId}/roles/{assignmentId}` has no test at all. The existing fix for it
  (an out-of-scope revoke answers 404, not 403 — rule 16) has zero regression coverage protecting
  it. Cheap to add; same shape as the isolation tests already written for location/category/product.
- [ ] `RoleController.create`/`.update` write successfully, then read the result back through a path
  that separately requires `ROLE_READ`. A caller holding `ROLE_MANAGE` but not `ROLE_READ` gets a
  committed write followed by a 403 — looks like failure, wasn't. Fix: return the view without the
  extra permission check, the way `RoleAssignmentService.assign` already does.
- [x] ~~No idempotency or grace window on `/auth/refresh`.~~ Done 2026-09-28, plan 19f.2: a 30-second
  retry grace while the successor is unused. Original entry: A dropped response (mobile network hiccup)
  reads as token theft — revokes the whole session family, forces re-login. This is exactly the
  population plan 02 was written for ("field staff work from phones"). **Depends on:** the Phase 3
  platform-wide idempotency mechanism (see `PROGRESS.md`'s Phase 3 checklist) — could also be a
  narrower, `/auth/refresh`-specific fix before that lands, if it becomes a real complaint sooner.
- [ ] Username and role-code creation are read-check-write; a race loser gets a generic
  `COMMON.VALIDATION_FAILED` instead of `IDENTITY.USERNAME_TAKEN`/`ROLE_CODE_TAKEN`. Not wrong, just
  a worse error message under a race that's rare in practice (two admins picking the same new
  username in the same instant). `catalog.PriceListRepository.insertIfAbsent` is the pattern to
  copy if it's ever worth the effort.
- [ ] **Refused administrative calls append an audit row each, with no rate limit** (audit of plan 38, finding 8):
  a `USER_MANAGE` holder can grow the append-only `platform.audit_log` without bound by hammering a hidden or
  non-dominated id. Same shape as the existing `PERMISSION_DENIED` rows. Fix when it matters: collapse repeats
  (one row per actor + entity + action per minute) or rate-limit the refused path. Not measured at scale.
- [ ] **`POST /users/{id}/password` needs no current password, even for oneself** (audit of plan 38): a stolen
  access token can reset its owner's password and lock them out. R5 allows self-reset on purpose (an administrator
  fixing their own), so this is the self-service change-password question, not an R5 gap: a self-reset should
  demand the current password, and an administrator resetting *another* account should not.
- [ ] `createdBy` / "recorded by" on other modules' documents (sales, purchasing, accounting, stock) carries the
  creator's account id; for a document created by a super admin that id names a hidden account (audit of plan 38,
  finding 4). The web resolves it through `GET /users/{id}`, which answers 404 for a non-super-admin. Decide whether
  to blank it per caller (as `grantedBy` now is) or accept it; revisit with plan 39.
- [ ] `SessionPruner` (a `@Scheduled` sweep) lives in `internal/service` instead of `internal/job`
  per the guide's own package table — rule 5 (`@Transactional` only in `internal/service`) makes
  moving it non-trivial. Cosmetic; not touching this until a real second scheduled job exists to
  justify creating `internal/job` for real (guide's own "create a package when its first file
  exists" rule).
- [ ] Six javadoc blocks are orphaned by `@Transactional` sitting above them instead of below —
  `Account.java`, `RefreshToken.java` (x2), `RoleService.java`, `RoleAssignmentService.java`,
  `SessionController.java`. Same defect already fixed in `catalog`. Pure formatting; batch-fixable
  in five minutes whenever this file's other identity items get touched.
- [ ] `TestIdentities.java`'s comment on `superAdminRole` still says `SUPER_ADMIN` "is matched by
  code, so there can only be one" — no longer accurate now that we know why that assumption was the
  bug. Fix the comment to explain the real invariant (`system_role = true`, enforced by
  `role_super_admin_code_is_system_only`).
- [ ] `UserService.create` stamps a caller-supplied `organizationId` without validating it exists and
  is active through `organization`'s published API — every other cross-module reference in the
  codebase does this check; this one was missed.
- [ ] Plan docs 02 and 04 still carry stale status lines ("awaiting approval" / "draft for review")
  for work that's shipped and tested. Plan 02 §5/§15 name three V1 starter roles (Branch Manager,
  Warehouse Manager, Delivery Man) that were never actually seeded — not wrong, since plan 04 made
  roles organization-bound after the fact and there's no organization to seed them into at migration
  time, but the gap was never written down as a deviation.

## supplier

Built 2026-09-08 (plan 06). Audited the same day by `module-auditor` and `definition-of-done-auditor`
— the build-breaking, silent-data-loss and untested-guard findings were fixed immediately (see
`PROGRESS.md`'s decision log); everything below is what was deliberately left for later.

- [ ] **Supplier self-service portal** — a supplier logs in on their own (separate frontend) and
  sees, read-only: what they've supplied and when, how much they're owed, how much has been paid.
  **Depends on:** `purchasing` (Phase 4 — GRN records are "what/when supplied") and `accounting`
  (Phase 3/4 — the AP ledger tagged with `supplier_id` is "owed/paid"). Neither exists yet, so
  there is nothing for a portal to read today. **Not `identity`'s staff RBAC** — a supplier needs
  exactly one thing, read-only access to their own record, not a role/permission/scope hierarchy
  built for staff with different permissions at different locations. The right shape is a much
  simpler ownership check (a credential stamped with one `supplier_id`; every query it can run is
  filtered to that id) — plan this properly once `purchasing` and `accounting` exist and the AP
  ledger's actual shape is known, rather than guessing at it now.
- [ ] A concurrent duplicate create (two requests, same code or BIN, at the same instant) is
  correctly blocked by the database — no duplicate row is ever created — but the loser sees a
  generic `409 COMMON.VALIDATION_FAILED` instead of `SUPPLIER.CODE_TAKEN`/`SUPPLIER.BIN_TAKEN`, and
  the server logs a WARN claiming a missing service check for a race the service could not have
  caught. Same shape as identity's username/role-code item and organization's location-code item (closed by plan 25: structure writes take a per-organization lock)
  above; the fix everywhere is the same — catch `DataIntegrityViolationException` in the service
  and map the constraint name to the specific code. Proven with a real two-thread test during the
  audit (not committed).
- [ ] An `ARCHIVED` supplier still accepts new addresses and contacts — `requireManageable` checks
  permission and scope but never status, so "archived master data is read-only"
  (`LifecycleEntity.requireActive`, and `Supplier.update`'s own guard) holds for the parent's own
  fields and not for its children. `UomConversionService` has the identical gap. Decide
  deliberately — either call `requireActive()` before a child mutation, or state in the plan that
  children stay editable on an archived parent and why.
- [ ] `GET /api/v1/suppliers?organizationId=` is unbounded. Plan 06's whole premise is that
  individual farmers are a first-class, high-count part of this supplier base — this is the one
  list in the module actually likely to grow large. **Depends on:** the same project-wide
  pagination convention `catalog`'s equivalent item below is waiting on.
- [ ] `SupplierView` returns bank account number, routing number and mobile-banking number to every
  holder of `SUPPLIER.READ`, in both the list and single-get response — a read-only clerk who can
  list suppliers can read every supplier's settlement details in one request. Plan 06 justifies
  collecting the fields for `purchasing`'s future payment step; it never states whether reading them
  should need more than `READ`. Needs a recorded decision, not necessarily a code change.
- [ ] The cross-organization child-ownership guard (`SupplierAddressService`/
  `SupplierContactService`'s `.filter(candidate -> candidate.getSupplierId().equals(supplierId))`)
  had zero test coverage until the 2026-09-08 audit — every existing isolation test paired an
  out-of-scope *parent* with a child id, which 404s one step earlier and never reaches the filter.
  One address case is now covered (`SupplierIsolationIT.foreignAddressIdUnderOwnSupplierIsNotFound`);
  the identical contact case is not.
- [ ] Reachable but untested error codes: `SUPPLIER.ORGANIZATION_INACTIVE`,
  `SUPPLIER.ADDRESS_NOT_FOUND`, `SUPPLIER.CONTACT_NOT_FOUND`. Two of five database `CHECK`
  constraints (`supplier_mobile_provider_valid`, `supplier_lead_time_not_negative`) have no raw-SQL
  test, though plan 06 said the mobile-provider one would.
- [ ] `SupplierApiIT.sameCodeDifferentOrganizationAllowed`'s first `POST` result is never asserted —
  if that create silently failed, the test would still pass while proving nothing about
  per-organization code scoping. Assert its status like every other fixture helper in the class does.
- [ ] `SupplierQuery.existsAndActive`/`organizationOf` have no production caller yet (only the
  published-API test uses them) — the interface's own javadoc claims nothing is added speculatively.
  Either true once `purchasing` exists, or the comment should say they were published ahead of the
  caller deliberately.
- [ ] `V4__identity.sql`'s file-level comment previously named `partner` as a future schema; the
  wording it now carries is deliberately vague about the eventual login-portal schema's real name,
  since that hasn't been designed — revisit when the portal item above is actually planned.

## customer

Built 2026-09-08 (plan 07). Audited the same day by `module-auditor` and `definition-of-done-auditor`
— the build-breaking, silent-data-loss and untested-guard findings were fixed immediately (see
`PROGRESS.md`'s decision log); everything below is what was deliberately left for later.

- [ ] **`convert()`/`qualify()`/`deactivate()`/`reactivate()` are not concurrency-safe despite being
  designed idempotent.** `convert()` is documented "a no-op if already `CUSTOMER`" — true
  sequentially. Under real concurrency (measured: six parallel `convert()` calls on one lead), one
  succeeds and five collide on `@Version` inside the same transaction and surface as
  `412 COMMON.VERSION_CONFLICT` on an endpoint that accepts no `If-Match` — a precondition failure
  for a precondition the caller never sent. No data is lost (`convertedAt` is stamped once
  regardless), but the error is wrong, and the module's own stated reason for existing — an
  e-commerce sync that will retry in parallel — is exactly the caller this bites. **This is a real
  instance of the class Phase 3's idempotency guard (plan 08) is meant to generalise**; a narrower
  fix (catch the optimistic-lock failure in `CustomerService`, reload, return 200 if already at the
  target stage) could land sooner if this becomes a live complaint.
- [ ] A concurrent duplicate create (same code, BIN, or external reference, at the same instant) is
  correctly blocked by the database — no duplicate row is ever created — but the loser sees a
  generic `409 COMMON.VALIDATION_FAILED` instead of the specific `CUSTOMER.*_TAKEN` code. Same shape
  as the identical item under `supplier`, and the same fix. This one matters more here:
  `CUSTOMER.EXTERNAL_REFERENCE_TAKEN`'s own description tells a caller "treat this as the existing
  customer, not a new one" — a concurrent or retried sync never sees that code and cannot follow it.
- [ ] An `ARCHIVED` customer still accepts new addresses, contacts and interactions — same gap as
  `supplier`'s children, and `CustomerRulesTest.archivedIsReadOnly` asserts "archived is read-only"
  by name while the code only enforces it for the parent's own fields.
- [x] **Resolved 2026-09-24, the hard way — this item was left open when `sales` was planned, and
  the exact failure it predicted happened.** `CreditPolicyQuery.creditLimitOf`'s `Optional.empty()`
  still means three different things, and `SalesOrderService.requireWithinCreditLimit` picked the
  "active customer, no limit configured -> unlimited" reading without ever closing off the other
  two — so an archived customer's `empty()` (meant, per the interface's own javadoc, as "the safe,
  closed answer") was read as unlimited credit instead (definition-of-done-auditor, third pass,
  live: archive a customer with a 5000 draft sitting against a 1000 limit, confirm it anyway,
  deliver it — the goods went out). The contract itself was left exactly as ambiguous as this entry
  originally found it; the fix was in the consumer, not the interface: `SalesOrderService.doConfirm`
  now calls `SalesValidation.requireActiveCustomerInOrg` again at confirm time (not just at order
  creation), so an archived customer is refused with `CUSTOMER_INACTIVE` before the credit check —
  reading `creditLimitOf`'s `empty()` as "unlimited" is now only ever reached for a customer already
  known to be genuinely active. Flagged here for whoever next calls `creditLimitOf` from a new
  consumer: the ambiguity in the published contract is still there, only worked around once.
- [ ] `GET /api/v1/customers?organizationId=` and `GET /customers/{id}/interactions` are unbounded —
  measured, 250 seeded rows returned in one response with no cap. Unlike `supplier`/`catalog`'s
  equivalent items, this table is *designed* to grow without staff involvement (plan 07: e-commerce
  sync, every walk-in lead). **Depends on:** the same project-wide pagination convention `catalog`'s
  item is waiting on — this module is the strongest case yet for actually deciding it.
- [ ] The cross-organization child-ownership guard (`CustomerAddressService`/`CustomerContactService`/
  `CustomerInteractionService`'s ownership filter) had zero test coverage until the 2026-09-08 audit,
  for the identical reason as `supplier`'s equivalent item — one address case is now covered
  (`CustomerIsolationIT.foreignAddressIdUnderOwnCustomerIsNotFound`); the contact and interaction
  cases are not.
- [ ] Reachable but untested error codes: `CUSTOMER.ORGANIZATION_INACTIVE`,
  `CUSTOMER.ADDRESS_NOT_FOUND`, `CUSTOMER.CONTACT_NOT_FOUND`, `CUSTOMER.INTERACTION_NOT_FOUND`. Plan
  07's own test list asks for "same code/BIN/reference in a second organization → allowed" in both
  directions; only the refusal direction shipped. No stale-`If-Match` (412) test exists for any
  child row, and contact's own `PUT` is never exercised at all.
- [ ] `DELETE` on a child address/contact/interaction takes no `If-Match`, while `PUT` on the same
  resource requires one and is version-checked — the lost-update `@Version` exists to prevent is
  reachable by deleting instead of updating. Either add the precondition to the three deletes or
  record why a delete is exempt.
- [ ] `convertedAt` is stamped from `Instant.now()` inside the aggregate and cannot be supplied by
  the caller, unlike `CustomerInteraction.occurredAt`, which makes the opposite case for the
  identical kind of column (rule 9: "a visit is often logged after the fact"). Matters once a
  backfill from an existing e-commerce store needs to import a real historical conversion date
  instead of stamping every imported customer with the import date.
- [ ] Plan 07 states `assignedTo`'s validity "if ever checked, is a service-level call to identity's
  published api" — `identity` has no `api/` and nothing may import it (`ModuleBoundaryTest`
  enforces this), so that remedy cannot be written as stated. The `V8` migration comment is
  accurate; the plan is stale. Either correct the plan to say `assignedTo` is unvalidated and why,
  or design the same dependency-inversion `AuthorizationService` already uses for a validation path.
- [ ] `CustomerService.create` trusts `command.organizationId()` down to `ScopeRef.organization(...)`,
  which NPEs (`500 COMMON.UNEXPECTED`) on a null rather than a clean `400`. Bean Validation's
  `@NotNull` on the HTTP request record covers every caller today; guard it in the service too for
  a future non-HTTP caller (a job, a sync) that builds the command directly.

## organization

- [ ] **No write attribution anywhere.** `created_at`/`created_by`/`updated_at`/`updated_by` exist on
  every table, but nothing ever populates the `_by` half — every row's `created_by`/`updated_by` is
  `NULL`, on every module, not just organization. There's no `AuditorAware`/`@EnableJpaAuditing`
  wired in at all. The comment on `AuditableEntity` excusing this ("until identity exists") describes
  a condition that's been false since Phase 1 — identity has existed the whole time since. Worth
  fixing once, at the platform level (an `AuditorAware<UUID>` reading `AuthorizationService.current()`),
  not per-module.
- [ ] No deliberately chosen database/connection timeouts anywhere — Hikari's defaults only
  (`connection-timeout`, `statement_timeout`, `default-transaction-timeout` are all unset). A
  platform-level gap that organization's endpoints happen to be the ones that would surface it first
  (long-held locks during archive checks).
- [ ] `@Transactional` sits above the javadoc on all three `update()` methods
  (`OrganizationService`; the `BranchService` and `WarehouseService` copies were deleted by plan 25) — same defect already fixed in
  `catalog`. The module `catalog` was told to copy still has the older shape of its own bug.
- [ ] Three `Organization.java` validation methods (`validCurrency`, `validFiscalMonth`,
  `validTimezone`) throw `IllegalArgumentException` instead of a `DomainException` with a real error
  code — breaks the one-exception-class rule. Masked today because Bean Validation catches bad input
  at the boundary first; would matter for a future importer or repair script that bypasses the API.
- [ ] `Organization.timezone` has an aggregate-level guard on write but no defense on read — a bad
  value written by a repair script makes `getTimezone()` throw an exception `GlobalExceptionHandler`
  doesn't map, landing as a generic 500. This is the method `accounting` will call on every posting
  to decide a fiscal period, so worth closing before Phase 3, not urgently before then.
- [ ] `OrganizationController`'s class javadoc still says "**Unauthenticated.** ... Do not expose
  this build to a network" — stale since Phase 1 slice I added real auth in front of it.
- [ ] Plan 01's own hand-verification curl walkthrough is unrunnable as written (stale field names,
  no auth header, predates `fail-on-unknown-properties` being turned on app-wide) — same defect
  class already found and fixed in plan 05's walkthrough. Cosmetic, but "the human runs this by hand
  to verify" is a real rule 1 requirement, so it should actually run.
- [ ] Plan 01's "Open questions" section still lists four unclosed questions; two of them (shared
  stores of stock, BIN mandatory) were effectively settled by what shipped, just never marked closed.

## catalog

- [ ] `Product.shelfLifeDays` has no validation anywhere — not the request record, not the aggregate,
  not the database. `POST` with `-5` is accepted and stored as `-5`. Same defect class already fixed
  for `netWeight`/`reorderPoint`/`countryOfOrigin` on the same aggregate; this one field was missed.
  **Depends on:** nothing — self-contained, cheap fix (guard + `@Positive` + a `CHECK`, matching the
  existing siblings exactly).
- [ ] 8 of 23 published `CatalogError` codes have zero test coverage. One of them
  (`PRODUCT.CONVERSION_NOT_FOUND`) guards a genuine cross-product isolation check — deleting that
  guard today keeps the whole suite green.
- [ ] `GET /products` and `GET /categories` are fully unpaginated — fine at dozens of SKUs, a real
  problem at the thousands plan 05 itself describes as the actual target catalog size. No stated
  reason for the omission in the plan. **Depends on:** deciding a pagination convention once,
  project-wide (cursor-based, per spec §13.1) rather than solving it ad hoc per endpoint.
- [ ] `Product.attributes` (the JSONB escape hatch) has no size cap anywhere — not the request, not
  the aggregate, not the migration, not `application.yaml`'s request-body limit (there isn't one).
  Low severity today (single-tenant, staff-only, no untrusted public writer), but the one genuinely
  unbounded input in the module.
- [ ] A `PROGRESS.md` decision-log entry claims a fix ("`@Transactional` reordered in all three
  services") that's only applied to 1 of 3 — `UomService`/`TaxCodeService` still have the old shape.
  Same underlying bug as organization's item above; fixing all of identity/organization/catalog's
  instances of this in one pass is probably the efficient move whenever this gets picked up.
- [ ] The price-upsert race-safety mechanism (`PriceListRepository.insertIfAbsent`, an atomic
  `INSERT ... ON CONFLICT DO NOTHING`) is real and was proven correct with an actual two-thread test
  during the audit — but that test was temporary and deleted, so nothing committed protects the
  mechanism from a future regression. Same for the "no N+1" query-count claim on catalog's list
  endpoints — true today, measured once, not locked in by a committed test.
- [ ] `UomConversionRepository.findByProductId` has no `ORDER BY`, unlike every other list method in
  the module — `GET /products/{id}/conversions` returns rows in whatever order Postgres feels like.
- [ ] `Uom` and `TaxCode` carry full archive/activate machinery in the schema (status column, CHECK
  constraint) with no endpoint that can ever reach `ARCHIVED` through the API — only reachable by
  raw SQL, which is how the one test exercising it seeds the row. Either add the two endpoints or
  note in the plan why they're deliberately absent.

## sales

- [ ] **A non-blocking "soft demand estimate" concept, distinct from `stock_reservation`.** Raised
  directly by the business (2026-09-15, plan 11 design discussion): day-to-day demand planning for
  raw milk is soft — "tomorrow's demand looks like 200kg, we expect 180kg in stock" is a planning
  number nobody should be blocked by, not a hold on real stock. The actual binding transaction is
  the delivery entry itself, recorded when it happens (20kg to customer A, 10kg to customer B —
  a plain `StockLedger.post(ISSUE)` per delivery, already supported since plan 09). `inventory`'s
  `stock_reservation` (plan 11) is deliberately a *hard* lock and is the wrong mechanism for this —
  it exists for when a confirmed order genuinely needs to take stock off the table for everyone
  else (expected to matter once packaged/batch-tracked products like paneer/ghee/makhon/butter/
  cheese exist, where a real, shelf-life-limited unit is actually being promised to one customer).
  A soft estimate is closer to a planning artifact than an inventory concept — likely its own small
  thing (a saved number, maybe per customer/route/day) that never touches `stock_balance` at all.
  Design this against a real caller, the same discipline plan 09 used for reservations themselves.
  Not urgent — the business runs this off-system today.
- [ ] `SalesOrderService.requireWithinCreditLimit` reads a customer's other-order exposure with no
  lock across those other orders — two concurrent `confirm` calls for the same customer can both
  read the same pre-write exposure and both pass, together taking the customer past their limit.
  Documented in the method's own javadoc as a known, accepted gap (the identical race plan 13's
  payment allocation was eventually proven to be serialized by a different lock already in the call
  path, not a dedicated one — no such incidental serialization exists here). Closing it for real
  needs a customer-level lock this module does not currently take anywhere. Confirmed still open by
  the definition-of-done-auditor's third pass (read, not re-proven — it was proven live in the
  2026-09-22 round that first found it).
- [ ] `GET /customers/{customerId}/statement` (`accounting.LedgerQueryImpl`, exposed via `sales`) is
  unbounded when `from`/`to` are omitted — a customer's entire history returns in one response, same
  shape as the already-tracked `supplier` statement item above. Flagged by the definition-of-done-
  auditor's third pass by reading the query, not measured against a populated table.
- [ ] `POST /api/v1/recurring-order-templates` accepts an `Idempotency-Key` header per the plan's own
  manual-verification curl example, but `RecurringOrderTemplateController` ignores it deliberately —
  matching `Customer`/`Location`'s own master-data convention (`ETag`/`If-Match` instead). A retried
  create makes a duplicate template. Not a bug in the code; the plan's own verification step is
  written as though the endpoint were idempotent when it isn't — correct the doc, or decide this one
  master-data endpoint should actually honor the header (inconsistent with the rest of the module's
  master data if so).
- [x] **Resolved 2026-09-24.** `SalesConcurrencyIT`'s round-4 deadlock-avoidance test (and the two
  round-5 quick-sale ones) proved the race didn't crash or deadlock, but not that the race was
  actually contended — measured by a prior audit: with quick sale's sequence pre-allocation
  reverted, the staged-delivery test caught it 2/5 runs and the staged-invoice test 0/5. All three
  now use the blocker-connection pattern from `PurchasingConcurrencyIT`/`AccountingPostingIT`: a raw
  connection holds the contended row (batch X's `stock_balance` row; the shared product's
  `stock_balance` row; the organization's `fiscal_period` row), the side that would close the cycle
  on the buggy code starts first and is awaited into Postgres's lock queue (`pg_blocking_pids`),
  then the other side, then the blocker rolls back. Mutation-tested 5 runs each: reverting
  `DeliveryService`'s `(productId, batchId)` consume sort fails the round-4 test 5/5; reverting only
  quick sale's `DLV-` pre-allocation fails the staged-delivery test 5/5 (staged-invoice passes);
  reverting only its `SINV-` pre-allocation fails the staged-invoice test 5/5 (staged-delivery
  passes); reverting all four fails both 5/5. Every failure is a real Postgres `40P01` surfacing as
  503 `COMMON.CONCURRENT_CONTENTION`. Green 5/5 with the fixes restored.
- [ ] **Split deliveries of one order line can drift by 0.0001 per extra delivery.** Plan 15 prices an
  invoice line from its order line's quote cumulatively *per delivery line* (the row the invoice has
  locked), so billing one delivery in any number of parts adds up exactly, and a single full delivery
  (every quick sale) is exact. An order line delivered in several deliveries rounds each delivery's
  share once, so the total can differ from the quote by at most 0.0001 per extra delivery when the
  shares don't divide evenly. Exact across deliveries needs the order line locked while invoicing —
  a new lock in the invoice path's order, deliberately not added without a concurrency pass.
- [ ] `purchasing` still uses `internal/web/response`; guide §1 says `web/view` (sales moved in plan 15).
- [x] **Resolved 2026-09-24, same day it was found.** `QuickSaleApiIT.replayCreatesNothing` asserted
  less than its name claimed: it counted orders and deliveries by the *original* response's own id,
  so a replay that created a second row under a different id would not have been caught by those two
  assertions — only the invoice and receipt counts actually exercised the replay. Fixed by counting
  order/delivery rows by organization+customer instead (matching how the invoice/receipt counts
  already worked), and adding a `payment_allocation` count — plan 14 itself names that table as part
  of what a quick-sale replay must not duplicate, and nothing asserted it before.

- [ ] **No correction path for a wrong `SalesInvoice`, `SupplierInvoice` or `DirectPurchase`.**
  Their journal entries are refused by the generic reversal endpoint (`ManualJournalService`'s
  `ENTRY_OWNING_DOCUMENT_TYPES` — reversing them would desync billed quantities or stock from the
  ledger), a billed delivery cannot be reversed (`SALES.DELIVERY_ALREADY_INVOICED`), and no module
  offers its own correction. Today a mistake is corrected in the ledger only, by a manual adjusting
  journal entry; the invoice itself stays as recorded. The real fix is a credit note (and its
  purchasing twin), which is returns — explicitly deferred in `CLAUDE.md`. Found by the sixth
  `module-auditor`/`definition-of-done-auditor` round (2026-09-24).
- [ ] **`ReservationService.lockCandidateBalances` cannot lock a balance row that doesn't exist
  yet.** A batch first received into the location (a transfer-in of an older batch) after a
  delivery reversal's up-front lock, but before its re-reservation, is locked by `reserve()` after
  rows the reversal already holds — a concurrent confirm on that product can still deadlock with it.
  Narrow (milliseconds); PostgreSQL aborts one side and the caller gets a retryable
  `COMMON.CONCURRENT_CONTENTION`, no data is wrong. Closing it needs one lock per
  (location, product) taken first by every stock-touching command — an inventory-wide change, not a
  sales fix. The method's own javadoc now states the limit (sixth round, 2026-09-24).
- [ ] **The credit check re-reads every order the customer ever placed.**
  `SalesOrderRepository.findLineExposureRowsForOtherOrders` must include `DELIVERED`/`CLOSED`
  orders (they can still hold delivered, unbilled value), so a fully invoiced order from years ago
  is still read, with a correlated sum over its invoice lines, on every confirm — while the order
  row is locked. Correct today, slower every year. The fix is an `invoiced_quantity` column on
  `sales_order_line`, maintained in the invoice transaction the way `delivered_quantity` already is,
  so the query can skip lines where `invoiced >= committed` through an index. Schema change — needs
  a plan. Not measured (sixth round, 2026-09-24).
- [ ] **Quick sale holds the `DLV-`/`SINV-`/`RCT-` counter rows for its whole transaction.** The
  round-5 deadlock fix pre-allocates every number before the first stock lock, so staged
  deliveries, invoices and receipts in the organization wait behind a quick sale's credit check,
  reservation and consumption, not just its posting tail (sequence lock wait is capped at 5s, then
  503). Accepted trade-off: the alternative was the reproduced deadlock. Revisit only if measured
  contention says so (sixth round, 2026-09-24).
- [ ] `GoodsReceiptService`/`SupplierInvoiceService` still post unconditionally: purchasing requires
  quantity and cost `> 0`, but a quantity × cost small enough to round to 0.0000 would be refused by
  accounting (`ACCOUNTING.JOURNAL_LINE_DEBIT_XOR_CREDIT`). Sales skips a zero-total posting since the
  sixth round; purchasing has the same shape at a far smaller exposure (sixth round, 2026-09-24).

- [ ] **Plan 16 — two counter sales registering the same new phone at the same instant:** one
  succeeds, the other is refused with `CUSTOMER.PHONE_TAKEN` instead of being matched to the
  customer just created (measured, module-auditor 2026-09-24). A retry succeeds and matches. A real
  fix means serializing the phone lookup with registration (a lock taken before the lookup, or
  find-or-register in one call in `customer`) — not worth it for a race one counter cannot produce.
- [ ] **Plan 16 — `GET /customer-prices` (a customer's price history) is unbounded.** One row per price
  change per product; small for years at a distributor. Page it when a screen needs it.
- [ ] **Plan 16 — setting a customer price and pricing a draft line write no audit entry and no
  metric.** The price row itself is append-only history with `created_by`, so who set what and when
  is answerable; an audit-log entry would only add a second copy.
- [ ] **Plan 16 — losing a create race** (two creates of a template for the same customer, two
  customers with the same phone, or two prices for the same moment, at the same instant) gets the generic `409 COMMON.VALIDATION_FAILED`
  from the unique index rather than the named code — the same accepted pattern as code/BIN races.

- [ ] **Filter document lists by payment status** (from core plan 18e, owner 2026-09-27).
  `GET /sales-invoices`, `/supplier-invoices`, `/direct-purchases` show each row's live
  `paymentStatus`/`amountOutstanding`, but cannot filter on it: the status is computed from
  `accounting.payment_allocation` (rule 1 — never stored), so the list's keyset query on the
  document table cannot see it, and joining `accounting`'s tables from `sales`/`purchasing` breaks
  rule 4. Filtering in memory would return short, unpredictable pages. The real need ("what is
  still unpaid?") is an AR/AP aging read, which belongs with reporting: `accounting` publishing
  "open documents for this party/type" is the likely shape. Until then the web filters the page it
  has, and the customer/supplier statements already list what is outstanding.

## Repo-wide (not any one module's fault)

- [ ] No dependency-vulnerability scanning configured anywhere — no OWASP dependency-check plugin,
  no Dependabot config, nothing in `.github/workflows/build.yml` beyond `mvn verify`. Found
  independently by all three module audits; clearly a platform/CI-level gap, not a per-module one.
- [ ] Write attribution (see organization's item above) is actually repo-wide — every module's
  `created_by`/`updated_by` is NULL, everywhere. Listed once here since the fix is one platform-level
  change (an `AuditorAware<UUID>` bean), not three module-level ones.
