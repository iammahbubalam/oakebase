# Backlog

Small stuff. Corner cases, missing test coverage, rough edges, things that are genuinely fine to
leave for later, and things that can't be fixed yet because they need a module that doesn't exist.

**Not this file:** phase status, decisions made and why, what's done — that's `docs/PROGRESS.md`.
This file is the opposite: things *not* done, deliberately left for later, with enough context to
pick back up without re-deriving it. Nothing here is a safety or data-integrity risk — anything
that was got fixed immediately (see `PROGRESS.md`'s decision log for the identity/organization
CRITICAL and HIGH fixes, 2026-09-06).

When an item is fixed, delete it from here — this is a to-do list, not a history.

---

## identity

- [ ] `DELETE /users/{accountId}/roles/{assignmentId}` has no test at all. The existing fix for it
  (an out-of-scope revoke answers 404, not 403 — rule 16) has zero regression coverage protecting
  it. Cheap to add; same shape as the isolation tests already written for branch/category/product.
- [ ] `RoleController.create`/`.update` write successfully, then read the result back through a path
  that separately requires `ROLE_READ`. A caller holding `ROLE_MANAGE` but not `ROLE_READ` gets a
  committed write followed by a 403 — looks like failure, wasn't. Fix: return the view without the
  extra permission check, the way `RoleAssignmentService.assign` already does.
- [ ] No idempotency or grace window on `/auth/refresh`. A dropped response (mobile network hiccup)
  reads as token theft — revokes the whole session family, forces re-login. This is exactly the
  population plan 02 was written for ("field staff work from phones"). **Depends on:** the Phase 3
  platform-wide idempotency mechanism (see `PROGRESS.md`'s Phase 3 checklist) — could also be a
  narrower, `/auth/refresh`-specific fix before that lands, if it becomes a real complaint sooner.
- [ ] Username and role-code creation are read-check-write; a race loser gets a generic
  `COMMON.VALIDATION_FAILED` instead of `IDENTITY.USERNAME_TAKEN`/`ROLE_CODE_TAKEN`. Not wrong, just
  a worse error message under a race that's rare in practice (two admins picking the same new
  username in the same instant). `catalog.PriceListRepository.insertIfAbsent` is the pattern to
  copy if it's ever worth the effort.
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

## supplier (not yet built — see `docs/plans/06-supplier.md`)

- [ ] **Supplier self-service portal** — a supplier logs in on their own (separate frontend) and
  sees, read-only: what they've supplied and when, how much they're owed, how much has been paid.
  **Depends on:** `purchasing` (Phase 4 — GRN records are "what/when supplied") and `accounting`
  (Phase 3/4 — the AP ledger tagged with `supplier_id` is "owed/paid"). Neither exists yet, so
  there is nothing for a portal to read today. **Not `identity`'s staff RBAC** — a supplier needs
  exactly one thing, read-only access to their own record, not a role/permission/scope hierarchy
  built for staff with different permissions at different branches. The right shape is a much
  simpler ownership check (a credential stamped with one `supplier_id`; every query it can run is
  filtered to that id) — plan this properly once `purchasing` and `accounting` exist and the AP
  ledger's actual shape is known, rather than guessing at it now.

## organization

- [ ] `warehouse` has noticeably thinner test coverage than `branch` — the reference module's own
  weaker half. No isolation test asserts the actual *content* of rule 16 (identical error code, not
  just identical status) for warehouses the way `BranchIsolationIT` does for branches; no test
  exercises `WarehouseQuery.findById`; a few warehouse error codes are reachable but untested.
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
  (`OrganizationService`, `BranchService`, `WarehouseService`) — same defect already fixed in
  `catalog`. The module `catalog` was told to copy still has the older shape of its own bug.
- [ ] Three `Organization.java` validation methods (`validCurrency`, `validFiscalMonth`,
  `validTimezone`) throw `IllegalArgumentException` instead of a `DomainException` with a real error
  code — breaks the one-exception-class rule. Masked today because Bean Validation catches bad input
  at the boundary first; would matter for a future importer or repair script that bypasses the API.
- [ ] Branch-code uniqueness is read-check-write; a race loser gets a generic conflict code instead
  of `BRANCH.CODE_TAKEN` — same shape as identity's username/role-code item above, same fix pattern.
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
  warehouses, BIN mandatory) were effectively settled by what shipped, just never marked closed.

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

## Repo-wide (not any one module's fault)

- [ ] No dependency-vulnerability scanning configured anywhere — no OWASP dependency-check plugin,
  no Dependabot config, nothing in `.github/workflows/build.yml` beyond `mvn verify`. Found
  independently by all three module audits; clearly a platform/CI-level gap, not a per-module one.
- [ ] Write attribution (see organization's item above) is actually repo-wide — every module's
  `created_by`/`updated_by` is NULL, everywhere. Listed once here since the fix is one platform-level
  change (an `AuditorAware<UUID>` bean), not three module-level ones.
