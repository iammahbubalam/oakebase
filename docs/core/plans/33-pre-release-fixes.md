# Plan 33 — the pre-release fixes: author on records, a password policy, API docs only in dev, the role-code bug, and the launch line

Status: **instructed by the owner 2026-10-17** ("fix 1 2 and api docs should be only visible in dev profile, 4 5 skip, 7 fix" against the readiness list in `PROGRESS.md`). The plan is written before the code, as the project requires; the owner's instruction names the fixes, so it is built without a second approval step. Decisions that were mine to take are listed in §9 with their defaults.

Origin: the "V1 release readiness" entry of `docs/core/PROGRESS.md` (2026-10-17) and shared thread F-013 / F-011.

**Goal:** close the items that stood between "feature-complete" and "safe to put real money through", except the two the owner skipped (a backup and restore procedure; the owner's own hand-checks).

| # | Item | Size |
|---|---|---|
| A | **Who did it** — fill `created_by` / `updated_by` on documents and master data, and show the author on journal entries and documents | medium |
| B | **Password policy** (F-011) | small |
| C | **API docs only in dev** — `/v3/api-docs` and Swagger UI exist in the `dev` profile only | small |
| D | **F-013** — creating a role whose code exists in another organization is a 500 | small |
| E | **Declare launch** — applied migrations are frozen from now on | small |

**Schema:** none (every column already exists; this is the last change that could have been made in place). **New endpoints:** none. **New error code:** `IDENTITY.PASSWORD_TOO_WEAK`.

## A. Who did it

**Corrected finding.** The readiness entry said "no author is recorded on records" without qualification. Measured: the two **ledgers already record it** — `PostingServiceImpl` passes the signed-in principal into `JournalEntry` (`journal_entry.created_by`) and `InventoryService` into `StockMovement` (`stock_movement.created_by`); a stock count records `posted_by`. What is missing is narrower:

1. The 16 entities that extend `AuditableEntity` (sales orders, deliveries, sales invoices, customer receipts, purchase orders, goods receipts, supplier invoices and payments, direct purchases, customers, suppliers, products, categories, accounts, locations, org units, …) carry `created_by` / `updated_by` columns that **nothing fills**.
2. **No API response shows an author** for a journal entry or a document, so "who posted this invoice" needs a database query.

**Design.**
- Spring Data's auditing does the filling: `AuditableEntity` gets `@EntityListeners(AuditingEntityListener.class)` and its two fields `@CreatedBy` / `@LastModifiedBy`; one `@EnableJpaAuditing` configuration and one `AuditorAware<UUID>` (`platform/internal/jpa`) that returns the signed-in principal's id from the security context, or empty when there is none (a scheduled job, a listener after commit, a test with no caller) — an empty author stays `null`, never a made-up one. The timestamps stay Hibernate's `@CreationTimestamp` / `@UpdateTimestamp`.
- Show the author: `createdBy` (a UUID, nullable) is added to `JournalEntryView` and to the responses of the nine documents above. A UUID only: resolving it to a name needs `IDENTITY.USER_READ`, which a cashier does not hold, and `identity` has no published API by design.
- `updatedBy` is stored (and set on every change) but not shown in this plan.

**Tests.** Raw-SQL assertions through real requests: a document created by user X has `created_by = X` and `updated_by = X`; a later change by user Y moves `updated_by` to Y and leaves `created_by` at X; a journal entry created by posting an invoice carries the poster; a system-created row (the default chart of accounts after an organization is created) has no author; the responses carry `createdBy`. Mutation checks: remove the auditor bean; drop `@CreatedBy`; drop `@LastModifiedBy`; return the wrong id.

## B. A password policy (F-011)

`PasswordPolicy` — one small pure class, applied wherever a password is set (`POST /users` and the password change; **not** at login, so nobody is locked out by a rule change):

- at least **8** characters (the owner's warehouse staff type on phones; length plus the deny-list beats composition rules), and at most **72 bytes** in UTF-8 (BCrypt silently ignores everything after byte 72, so a longer password would be weaker than it looks);
- must not **contain the username** (case-insensitive) and must not be one repeated character;
- must not be on a **deny-list** of the commonly used passwords (compared lower-case, ignoring digits and symbols at the ends: `Password123!` is `password`);
- no composition rules (upper/lower/digit/symbol) — long and not-guessable beats "must contain a symbol".

A failure is `422 IDENTITY.PASSWORD_TOO_WEAK` with a sentence saying which rule, so the web can show it on the field. The bootstrap admin's password (from the environment) is **not refused** — that would stop a developer's `make run` — but a weak one is logged as a warning. **Tests:** `PasswordPolicyTest` (pure; every rule, the byte limit with multi-byte characters, the deny-list normalization), `UserApiIT` (create and change refused/accepted, nothing written when refused), mutation checks.

**Corrected finding.** The readiness entry said "any password is accepted". Measured: `BCryptPasswordHasher` already refused fewer than 5 characters and more than 72 bytes (a rule written for the owner's warehouse phones). What was missing was everything else: nothing refused a common password, the username inside the password, or one repeated character, and `IDENTITY` had no error code of its own for it. The identity policy is stricter (8) and sits in front of the hasher, which stays as the last guard.

**The web has a courtesy minimum of 5** (`identity/users/schemas.ts`); it must follow (8) — told in thread B-013.

## C. API docs only in dev

`springdoc.api-docs.enabled` and `springdoc.swagger-ui.enabled` default to **false** in `application.yaml` and are **true only in `application-dev.yaml`**. So the production image (profile `prod`), and any run with no profile, expose neither `/v3/api-docs` nor the Swagger UI: both answer 404. The web's type generation (`gen:api`) and the CI end-to-end job already start the backend with the `dev` profile. The integration tests that read the OpenAPI document turn it on in `AbstractIntegrationTest`. **Test:** a configuration test reads the effective settings of each profile (dev on; prod and default off) so a later edit that re-opens the docs fails the build.

## D. F-013

`RoleService.requireCodeNotReserved` loaded a role **by code across the whole platform** and filtered afterwards; with the same code in two organizations that is two rows and a 500. The question the check means is "is there a **system** role with this code?", so it becomes `existsByCodeAndSystemRoleTrue`; `BootstrapAdminService` asks for the system role by name for the same reason. **Test:** the same code created in three organizations succeeds; the same code twice in one organization is still `ROLE_CODE_TAKEN`; `SUPER_ADMIN` is still `ROLE_CODE_RESERVED`.

## E. Declare launch

The convention "pre-launch: edit migrations in place" ends the day the owner says the system has launched. The owner has said it (2026-10-17). From now on:

- **Applied migrations are frozen.** `MigrationFreezeTest` holds the SHA-256 of `V1`..`V18` and **fails the build** if any is edited or removed (the failure message says: add a new `Vn` instead). A new migration is simply a new file with the next number.
- `CLAUDE.md` and `AGENTS.md` (Conventions → Migrations) are rewritten to say so, and the "never wipe a local database" sentence stays.
- `docs/core/MIGRATIONS.md` is the short checklist for the first forward-only migration (additive changes first, defaults for new `NOT NULL`, indexes `CONCURRENTLY`, a lock timeout, one concern per file, and how to test against a populated database).
- The reviewed baseline is `V1`..`V18` as they are today: they run on every test start from an empty database, which is the only condition a fresh production install meets.

## Out of scope (this plan)

A backup/restore procedure and the owner's hand-checks (skipped by the owner); showing `updatedBy`; resolving an author to a name; the author on master-data responses; MFA, service accounts, approval limits; F-009 and F-010; the log-noise cleanup; the manufacturing, VAT and returns deferrals.

## Files (by path)

New: `platform/internal/jpa/{JpaAuditingConfiguration,ActorAuditorAware}.java`; `identity/internal/domain/PasswordPolicy.java`; tests `PasswordPolicyTest`, `ActorAuthorshipIT`, `ProfileConfigurationTest`, `MigrationFreezeTest` (+ `src/test/resources/migration-baseline.sha256`); `docs/core/MIGRATIONS.md`.
Changed: `platform/api/jpa/AuditableEntity.java`; `accounting` `JournalEntryView` + mapper and the nine document responses with their services; `identity/internal/service/{UserService,RoleService,BootstrapAdminService}.java`, `identity/internal/persistence/RoleRepository.java`, `identity/internal/error/IdentityError.java`, the user/password requests; `application.yaml`, `application-dev.yaml`; `AbstractIntegrationTest`; `CLAUDE.md`, `AGENTS.md`; `PROGRESS.md`; the shared threads (a new one for the web).

## Decisions taken (defaults)

1. Password minimum **8**, maximum **72 bytes**, a deny-list, no composition rules. 2. The bootstrap admin's password is warned about, not refused. 3. `createdBy` is a UUID, not a name. 4. The docs default to off and `dev` turns them on (rather than `prod` turning them off), so a new profile can never expose them by accident. 5. The launch is declared by the owner's instruction of 2026-10-17 and is its own commit, so it can be reverted on its own.
