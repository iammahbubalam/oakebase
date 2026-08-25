# Oakebase — Progress Checkpoint

**Read this first every session.** Update it when a slice lands.

| | |
|---|---|
| Current phase | **Phase 0 — Foundation** |
| Next action | Add Phase 0 dependencies to `pom.xml`, then write `ModuleBoundaryTest` |
| Last updated | 2026-08-26 |
| Blocked on | nothing |

Spec: `docs/architecture/02-architecture-specification.md` · Rules: `CLAUDE.md`

---

## Phase 0 — Foundation

Nothing business-facing. The point is that every rule in `CLAUDE.md` becomes mechanically enforced *before* there is code to violate it.

- [ ] **Dependencies** — `spring-boot-starter-security`, ArchUnit (test scope), `micrometer-tracing-bridge-otel`; bump Testcontainers off 1.20.6. **No modularity framework.**
- [ ] **Package skeleton** — empty module packages with `package-info.java`, `api/` + `internal/` in each
- [ ] **`ModuleBoundaryTest`** — our own ArchUnit rules: a module may reference another module's `api/` package and nothing else; `@Transactional` only in `internal/service`; no `double` for money. Prove it works: introduce a deliberate cross-module `internal/` import, watch the build fail, remove it.
- [ ] **Flyway baseline** `V1__baseline.sql` — schemas per module, `platform` tables (`idempotency_key`, `document_sequence`, `audit_log`)
- [ ] **Testcontainers base class** — real Postgres 18, reused across the suite
- [ ] **Error model** — `DomainException` + error code enum + single `@RestControllerAdvice`, response shape per spec §13.3
- [ ] **Idempotency** — table, interceptor, replay behaviour
- [ ] **Outbox** — `outbox` table, `@TransactionalEventListener(AFTER_COMMIT)` dispatch, `@Scheduled` poller using `SELECT ... FOR UPDATE SKIP LOCKED`, retry with backoff (spec §11.2)
- [ ] **Security** — JWT filter, refresh token store. Secret from env; **refuse to start if absent**.
- [ ] **Observability** — structured JSON logging, correlation ID in MDC, OTel wiring, Micrometer
- [ ] **CI** — `mvn verify` runs unit + boundary + integration tests

**Exit criterion:** the boundary test fails on a deliberate violation, and `mvn verify` is green without it.

---

## Phase 1 — Organization + Identity

`organization` first — `identity` depends on it for scope assignments.

- [ ] `organization` — organization, branch, warehouse. Full vertical slice: migration → aggregate → service → controller → Testcontainers test.
- [ ] `identity` — user, role, permission, `user_role_scope`
- [ ] `AuthorizationService` + `ScopeQuery` in `identity/api`
- [ ] **Test 6** — branch A user cannot reach branch B by direct id (404, not 403)

**Exit criterion:** Test 6 passes.

---

## Phase 2 — Catalog + Partner

- [ ] `catalog` — product, category, UoM + conversions, tax code, price list
- [ ] `partner` — party with CUSTOMER/SUPPLIER roles, addresses, contacts, terms
- [ ] `batch` master (product, batch no, manufactured/expiry dates)

**Exit criterion:** master data CRUD with scope enforcement working.

---

## Phase 3 — Inventory + Accounting  ← the phase that matters

Do not rush this one. Everything downstream assumes both ledgers are correct.

- [ ] `stock_movement` append-only ledger, signed quantities, always references a source document
- [ ] `stock_balance` derived row with `@Version`
- [ ] `stock_reservation` + expiry sweep job
- [ ] Adjustments (reason mandatory), inter-warehouse transfers as a movement pair
- [ ] Moving weighted average valuation
- [ ] Batch/expiry on the ledger grain; expired-batch blocking
- [ ] `account`, `fiscal_year`, `fiscal_period`
- [ ] `journal_entry` + `journal_line`, balanced by aggregate invariant **and** deferred DB constraint
- [ ] `REVOKE UPDATE, DELETE` on all ledger tables
- [ ] AR/AP as journal lines tagged with `partner_id`; index `(account_id, partner_id)`
- [ ] `payment_allocation`
- [ ] **Tests 2, 3, 4, 7**

**Exit criterion:** tests 2, 3, 4 and 7 pass.

---

## Phase 4 — Purchasing

- [ ] PO (draft → approved), partial receipt, over-receipt rejected beyond tolerance
- [ ] GRN → stock movements + `Dr Inventory / Cr GRNI`
- [ ] Supplier invoice → `Dr GRNI, Dr VAT Input / Cr AP[partner]`
- [ ] Payment → `Dr AP[partner] / Cr Bank` + allocation
- [ ] Document numbering under `SELECT FOR UPDATE`

**Exit criterion:** full purchase cycle, trial balance zero.

---

## Phase 5 — Sales

- [ ] SO confirm → availability check + credit exposure + reservation, all synchronous
- [ ] Delivery → consume reservation, issue movements, `Dr COGS / Cr Inventory`
- [ ] Invoice → `Dr AR[partner] / Cr Revenue, Cr VAT Output`
- [ ] Receipt → `Dr Bank / Cr AR[partner]` + allocation
- [ ] **Test 9** end-to-end

**Exit criterion:** Test 9 passes. This is V1.

---

## Decision log

Deviations from the spec, and choices the spec left open. Append; do not rewrite history.

| Date | Decision | Reason |
|---|---|---|
| 2026-08-26 | Spec accepted as written | — |
| 2026-08-26 | **No Spring Modulith or any modularity framework.** Own module model: package structure + ArchUnit rules. Own `outbox` table + scheduled poller instead of an event publication registry. | Keeps the module model, package layout and Boot version independent of a third party's release schedule. Costs ~1 day. |

---

## Open questions

Tracked in spec §2.3. Blocking status here.

| # | Question | Blocks | Status |
|---|---|---|---|
| Q-1 | Bangladesh VAT — Mushak 6.3 fields, gapless numbering required? | Phase 4 invoicing | **Ask an accountant.** Design supports either answer. |
| Q-2 | POS / offline in scope? | Nothing in V1 | UUIDv7 keys keep the door open |
| Q-3 | Credit-limit enforcement point | Phase 5 | Default: at SO confirmation |
| Q-4 | Negative stock permitted? | Phase 3 | Default: denied, per-warehouse flag |
| Q-5 | Landed cost on purchases | Deferred | Movement carries `unit_cost`, addable later |

---

## Notes to self

- `docker-compose.yml` and `Dockerfile` are currently in `.gitignore` and therefore untracked. Probably wrong — compose is normally tracked, `.env` is the part that stays secret.
- If the schedule slips, slip **Sales**, not the ledger tests.
- Reconciliation drift (test 2) is the alert that matters most in production. Wire it to something that pages you.
