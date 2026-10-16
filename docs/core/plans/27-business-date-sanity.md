# Plan 27 — a date the business can believe: no ledger fact from the far future (and an optional back-dating window)

Status: **approved by the owner 2026-10-16 ("go", the three defaults accepted) and built 2026-10-16 — see PROGRESS for the build notes and the two refinements below.**

> **Refinements made while building (nothing else differs):** (1) an opening-balance *stock* adjustment now posts under its own source type `OPENING_STOCK` (not `STOCK_ADJUSTMENT`) so the back-dating exemption can be recognised in the journal funnel, which sees only the source type; it is also blocked from the generic reversal. (2) `PostingService.requireOpenPeriod` (the zero-value period check) does not repeat the date rule - the stock funnel already applied it to the same movement.
Origin: plan 24 §5.4, P0 item 2 ("business-date sanity"). Re-measured against the code as it stands after plans 25 and 26 — the gap is
**smaller and different** from what plan 24 described, and this plan is sized to the real gap.

**Goal:** an `occurred_at` that is plainly a typo or a lie (next year, 2062) can no longer become a stock movement or a journal entry, whichever
path creates it — and the rule lives in exactly two places, not in 22 request records.

**In scope:** a future-date limit and an optional back-dating window, enforced at the two ledger choke points; one injectable `Clock`; error
codes; tests; a note for the web (B-005). **Out of scope:** §7. **Schema:** none. **New endpoint:** none.

## 1. What the code does today (measured, not assumed)

- **22 request records** take a caller-supplied `occurredAt` (adjustment, transfer, sales order, delivery, invoice, receipt, PO, GRN, direct
  purchase, supplier invoice/payment, manual journal, reversals, CRM interactions). **Nothing checks it** beyond "present".
- **What already protects the books:** every journal entry resolves its fiscal period (`PostingServiceImpl.resolvePeriod`). A date in a **closed**
  period, or in **no** fiscal year, is refused (`PERIOD_CLOSED`, `NO_PERIOD_FOR_DATE`). Since plan 26 that covers adjustments and transit losses too.
- **The real gaps:**
  1. a date in the **future but inside an existing fiscal year** (next month, "2026-12-31" when it is October) posts happily — it distorts
     the period the books are reported in and the stock-as-of reports;
  2. a **transfer** (dispatch / receive) is stock-ledger only — no journal, so **no period check at all**: a transfer dated 2099 is accepted;
  3. a date far in the **past inside a still-open period** (an old open year nobody closed) is accepted.
- **Not a gap, and why a blanket "no future dates" rule would be wrong:** `SalesOrderService.planDraft` deliberately dates a *prepared draft* on its
  **future delivery date** (recurring delivery templates), and a purchase/sales order may legitimately be dated ahead. Those create **no ledger fact** —
  stock is only *reserved*, nothing is posted. So the rule belongs where a fact becomes permanent (the ledger), not where a document is typed.
- No `Clock` is injected anywhere (43 `Instant.now()` sites), so no rule about "now" is testable today.

## 2. The rule

> **A ledger fact (a journal entry, a stock movement) may not be dated later than `now + futureSkew`, and — only if the deployment turns it on —
> not earlier than `now − backdateWindow`.**

| Limit | Default | Why |
|---|---|---|
| `futureSkew` | **24 hours** | covers every timezone and a clock a few hours off; "tomorrow" is never a real posting date. Absolute instants, so the policy needs no organization timezone and can live in `platform` |
| `backdateWindow` | **off** | back-dating is already governed by closing fiscal periods — the standard control. A window on top is a *posting-window* policy some businesses want and others do not; it is ~5 lines, tested, and configured per deployment (single-tenant: "configured, not modified") |

Both are deployment settings (`oakebase.business-date.max-future` / `.max-backdate`), not per-organization columns: one deployment serves one business.
If a multi-company deployment ever needs different windows per company, an `organization` column is an **additive** change; nothing here blocks it.

**Exemptions (explicit, in one place):** an *opening balance* (an adjustment with reason `OPENING_BALANCE`, a journal of type `OPENING_BALANCE`) is
exempt from the **back** limit — a new company enters its opening stock dated at the start of its year — but never from the future limit.
A **reversal** is dated by the person correcting and follows the same rule as any entry (it may not be in the future).

## 3. Design — one rule, two choke points

| Layer | Class | Responsibility |
|---|---|---|
| Time source | `platform/api/time` — a `java.time.Clock` bean (`systemUTC`), overridable in tests | the only place "now" comes from for this rule; the 43 other `Instant.now()` sites are **not** refactored (out of scope, noted) |
| Policy | `platform/api/time/BusinessDatePolicy` (published, `@Component`, settings via `@ConfigurationProperties`) | `requireAcceptable(Instant occurredAt, boolean historicalAllowed)`; pure comparison; throws `DomainException(COMMON.DATE_TOO_FAR_AHEAD / DATE_TOO_FAR_BACK)` naming the limit and the offending date |
| Choke point 1 — journal | `accounting` `PostingServiceImpl.post` and `.reverse` (before `resolvePeriod`) | every document that posts is covered at once; `requireOpenPeriod` (used for zero-value postings) is covered too |
| Choke point 2 — stock | `inventory` `InventoryService.writeMovement` and `postTransferPair` | covers adjustments, the stock-only transfer legs, and anything future that moves stock |

Why only two places and not the request layer: 22 records would each need the check (and the next record would forget it); Bean Validation
cannot know "now" or the deployment settings; and it would wrongly forbid the future-dated *drafts* in §1. The choke points are where the date
becomes permanent, they already exist, and a new caller gets the rule for free.

**Future-proofing:** a future ledger fact type (production run, stock count, bank reconciliation) passes through the same two funnels and is covered
without new code. If a *third* rule about dates arrives (for example "not before the organization's go-live date"), it is another method on
`BusinessDatePolicy` — the callers do not change. Per-organization limits would replace the two property reads with a lookup behind the same
method signature.

## 4. Failure modes

| Risk | Closed by |
|---|---|
| Rule fires after part of the work is done | the check is the first statement of each funnel, before any lock or write; a refused date leaves nothing behind (tested for movement, balance and entry) |
| A legitimate future-dated draft breaks | drafts are not ledger facts and are not touched; `SalesOrderService.planDraft` / recurring-template tests stay green (they are the regression guard) |
| Existing tests date things in the future | the fixtures' dates are mostly 2026-09/10; where a test uses a real far-future date for a ledger fact it will fail loudly — expected, fixed by dating it inside the window (list in the PR notes) |
| Server clock wrong | `futureSkew` absorbs hours; a badly wrong clock is an ops problem, and the error message prints the server's "now" so it is diagnosable |
| Opening stock refused by an enabled back window | the `OPENING_BALANCE` exemption; tested with the window enabled |
| Time-dependent tests flake | the `Clock` is a bean the rule tests replace with a fixed one |

## 5. API surface and error codes

- `COMMON.DATE_TOO_FAR_AHEAD` (422): "The date is more than N hours in the future." `COMMON.DATE_TOO_FAR_BACK` (422): "The date is older than the posting window of N days
  this system allows; ask an administrator." Both carry the offending date and the limit in `details`.
- New behaviour on the existing endpoints, **no field changes**: adjustments, transfers, deliveries, invoices, receipts, GRNs, direct purchases, supplier
  payments, manual journals and reversals dated beyond the limit are refused. B-005 tells the web (surface the message next to the date field).
- Permissions: none new. (Override by permission was considered and rejected: the platform contract cannot know a module's permissions, and an
  "enter any date" privilege is exactly the loophole this rule exists to close; the deployment setting is the escape hatch.)

## 6. Files (by path)

New: `platform/api/time/BusinessDatePolicy.java`, `platform/api/time/ClockConfiguration.java`, `platform/internal/time/BusinessDateProperties.java`;
tests `platform/BusinessDatePolicyTest.java` (no Spring, fixed clock) and `inventory/BusinessDateLedgerIT.java`.
Changed: `platform/api/error/CommonError` (+2 codes), `accounting/internal/service/PostingServiceImpl`, `inventory/internal/service/InventoryService`
(+ the transfer pair), `application.yaml` (documented defaults), `ErrorCatalogTest` fixtures if needed, docs (guide §6 trap row, PROGRESS, B-005).

## 7. Deliberately NOT in this plan

Per-organization limits; a go-live date; refactoring the 43 `Instant.now()` sites onto the `Clock`; date rules on non-ledger documents (orders, drafts,
CRM interactions); an override permission; timezone-aware "today" (the 24 h skew makes it unnecessary).

## 8. Tests (and the nine/ten)

- `BusinessDatePolicyTest`: now+23h accepted, now+25h refused; back window off accepts a 1990 date; on, refuses older than the window and accepts
  inside it; `historicalAllowed` skips only the back limit; messages carry the date and the limit.
- `BusinessDateLedgerIT` (real endpoints, raw-SQL-seeded books, fixed `Clock`): an adjustment, a transfer dispatch/receive, a delivery, a manual
  journal and a reversal each refused beyond the future limit with **nothing written** (no movement, balance or entry); a refused transfer date (the
  gap §1.2); an opening balance dated a year back accepted with the window on; a future-dated *draft* order and a prepared recurring draft still created.
- Test 8 (closed period) and test 5 (idempotency) stay green; a refused request with an `Idempotency-Key` does not store a response that blocks the corrected retry.
- Mutation checks (each must turn a test red): remove the call from `PostingServiceImpl`; remove it from the stock funnel; drop the `OPENING_BALANCE` exemption;
  compare against the wrong sign of the skew.

## 9. How the owner verifies by hand

1. Rebuild the dev database, `make demo`.
2. `POST /inventory/adjustments` with `occurredAt` = tomorrow + 2 days → 422 `COMMON.DATE_TOO_FAR_AHEAD`; `SELECT count(*) FROM inventory.stock_movement` unchanged.
3. `POST /stock-transfers` dated 2099 → the same refusal (it was accepted before).
4. A recurring-template draft for next week still prepares (`POST /recurring-order-templates/prepare…`).
5. Set `oakebase.business-date.max-backdate=30d`, restart; a delivery dated 60 days back → `COMMON.DATE_TOO_FAR_BACK`; an opening-balance adjustment dated at the start of the year still works.

## 10. Verification gates

`./mvnw clean verify -Ddocs.write=true` green (error catalog regenerates); one sonnet `module-auditor` scoped to the two choke points and the policy; commit proposed, not made.

## 11. Decisions for the owner (each has a default — "go" accepts all)

1. **Future limit 24 hours, enforced at the two ledger funnels only** (not on orders and drafts). *Default: yes.*
2. **Back-dating window off by default**, available as a deployment setting, because closing fiscal periods already governs it. *Default: off.* (Alternative: on at 31 days — stricter, but it would block a month-end adjustment into an old open period.)
3. **No override permission**; the deployment setting is the only escape hatch. *Default: none.*
