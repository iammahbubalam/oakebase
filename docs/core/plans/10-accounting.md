# Plan 10 — accounting (the general ledger)

Status: **shipped** — all 8 slices landed, `module-auditor` and `definition-of-done-auditor` both
run and their findings fixed (2026-09-14, `docs/core/PROGRESS.md` decision log). Originally
"draft for review · 2026-09-10 (rev. after the 'how does the industry model a company's whole
money history' discussion)".

## Why, and what's already decided

Phase 3's second half, and the one spec §1.4 puts first among "the three decisions that matter
most": *the general ledger is built before the first document that posts to it.* `inventory`
(plan 09) is in; this is the other spine. Nothing in `purchasing` or `sales` exists yet, and that
is the point — when they arrive they call a ledger that is already correct, already tested, and
already refuses an unbalanced entry.

### Plain statement of what this module is, and what it is not

The general ledger is one append-only notebook. Every event that has a money effect — anywhere,
for any reason — is written as one balanced entry (money in equals money out). That single
structure already records the whole life of a company:

- several founders investing different amounts → one entry per founder, each crediting that
  founder's own capital account;
- a founder contributing an asset in kind (a vehicle, equipment) rather than cash → same, the
  debit is the asset instead of the bank;
- a **new investor arriving mid-life**, possibly at a premium → one entry crediting share capital
  and share premium;
- a founder lending money rather than investing it → one entry crediting a *shareholder loan*
  (a liability, repayable — not equity);
- initial stock, equipment, fit-out, infrastructure → ordinary entries against asset accounts;
- day-to-day trading, profit and loss, further purchases → ordinary entries;
- owners taking money out → entries against a drawings/dividends account;
- year-end rolling profit into equity → one entry.

There is no money flow this cannot express, because that is the defining property of double-entry.
So "make accounting flexible enough for any case" is not a feature to build — a correct ledger
plus a freely extensible chart of accounts already is that. **Robustness here is a small, strict,
unbreakable core**, not a feature per scenario: every entry balances (checked twice), nothing is
ever edited (corrections are reversing entries), and the chart of accounts takes as many accounts
as the business needs.

Two things the industry keeps as **separate modules that post into or reference this ledger** —
and this plan keeps them separate too, as their own later plans (see "Related modules" at the
end): a **fixed-asset register** (the depreciation-schedule workflow — SAP "AA", Oracle "FA",
Dynamics all split it out), and a **shareholding / cap-table register** (ownership percentages and
share rounds — not double-entry; large companies keep it outside the ERP entirely). Folding either
into the ledger is the fragile choice; the ledger does not need them to be correct.

**Confirmed by the architecture, not reopened here.** Spec §9 settles the shape:

- **Full double-entry, decided (§9.2).** No "simplified ledger that upgrades later" — that is a
  data migration wearing a smaller costume. Every entry has ≥2 lines and Σdebits = Σcredits.
- **AR/AP are not separate tables (§9.5).** A receivable is a `journal_line` against the AR
  control account carrying a `customer_id`; a payable is the same against AP with a `supplier_id`.
  The subledger *is* the general ledger, so it cannot drift from it. **`customer_id` and
  `supplier_id`, not one `partner_id`** — corrected from spec §9.5's original single column now
  that `partner` is split (`docs/core/PROGRESS.md` decision log, 2026-09-08); indexed
  `(account_id, customer_id)` and `(account_id, supplier_id)` separately.
- **Balance enforced twice (§9.3).** The `JournalEntry` aggregate rejects an unbalanced entry
  with a clean domain error; a **deferred constraint trigger** re-checks the sum at commit, so a
  repair script or a future developer bypassing the aggregate still cannot leave the books
  unbalanced.
- **Ledgers are append-only (rule 3).** `journal_entry`, `journal_line` and `payment_allocation`
  get the same `platform.forbid_mutation()` trigger that already guards `audit_log` and
  `stock_movement`. Corrections are reversing entries (`reversal_of_id`), never edits.
- **Fiscal year July–June by default, configurable (§9.4).** Twelve periods, each `OPEN` or
  `CLOSED`. Posting into a closed period is refused inside the posting transaction (test 8).
- **Moving-average valuation and the standard postings (§9.6) are `inventory`/`purchasing`/
  `sales`' concern, not this module's.** Accounting does not compute what to debit or credit — it
  receives a balanced `JournalCommand` and records it. The standard-postings table in §9.6 is the
  contract those modules implement; this module only guarantees the entry balances, the accounts
  are real and postable, and the period is open.

**`accounting` depends on `organization` only** (plus `shared`, `platform`). Spec §5.1's matrix
row and its footnote ¹: accounting stores `customer_id`/`supplier_id` as plain `uuid` columns on
journal lines and *does not read* `customer` or `supplier` tables or APIs — the module that posts
the entry (`purchasing`/`sales`) already validated them. The `ModuleBoundaryTest` already forbids
`accounting` from reaching `customer`/`supplier`, and this plan does not change that. Accounting
reads `organization` for the org's `fiscal_year_start_month` and to validate a `branch_id` on an
entry, both through the published `OrganizationQuery`/`BranchQuery`.

### One real scoping decision, flagged not assumed

**`payment_allocation` ships as a table with its append-only guard, and no write path.** Spec §9.1
lists "payment allocation" in V1 accounting scope, and §9.5 explains why it earns its own
append-only table (partial payments, one payment across several invoices — genuinely not
derivable from the ledger). But its only writers are `purchasing`'s supplier-payment flow and
`sales`'s customer-receipt flow, neither of which exists. Building its service now means designing
the allocation contract against callers that cannot confirm it. So: the table, its
`forbid_mutation()` trigger and its grain land here (a migration later would touch real ledger
data); the service and endpoint arrive with the first payment document. Same discipline plan 09
used for `stock_reservation` and `quantity_reserved`.

### A platform primitive this module is the first to need

**`platform` gets a published `SequenceService`.** `journal_entry.entry_no` is a human-facing
reference (`JE-2026-000042`) printed on the trial balance and every report — it is `UK` in spec's
ERD. Gapless per-year numbering is what spec §14.3 designed `platform.document_sequence`
(reserved, unused since `V1__baseline.sql`) for: a counter row per `(scope, series, period_key)`,
incremented under `SELECT ... FOR UPDATE` inside the caller's transaction. Accounting cannot touch
`platform.document_sequence` directly (rule 4), so `platform` exposes
`platform.api.sequence.SequenceService.next(SequenceRef)` — the same "reserved table, built when
first needed, published so no module reaches the table" path plan 08 took for the idempotency
guard. It is small (one interface, one `@Component`, ~40 lines) and every document in Phase 4/5
needs it too. Gapless-vs-gapped stays **Q-1**: `next()` is gapless by construction (the
`SELECT FOR UPDATE` serialises the series); if Q-1 later permits gaps for a series, that series
switches to a Postgres sequence and the serialisation disappears — no schema change.

`document_sequence.branch_id` is used as a **scope id**, not strictly a branch: an org-level
journal entry (no branch) keys its counter on the organization id. The column keeps its name for
now; a rename is a cosmetic follow-up. `SequenceService`'s javadoc states this.

## In scope

Built in this order (guide §5), each a reviewable slice:

1. **`platform` `SequenceService`** — `SequenceRef(scopeId, series, periodKey, prefix)`,
   `long next(SequenceRef)` and `String format(SequenceRef)` (prefix + zero-padded value).
   `SELECT ... FOR UPDATE` on `platform.document_sequence`, insert-if-absent, increment, return.
   Runs in the caller's transaction (no `@Transactional` of its own — like `IdempotencyGuard`).
   `SequenceServiceIT`: two threads on one series get consecutive values, never a gap or a dupe.
2. **`account`** (`V10__accounting.sql` table 1) + `Account` aggregate + `AccountService` +
   `AccountController` — chart of accounts CRUD, archive/activate, the `role` mapping. **N-level
   hierarchy** (`parent_id`, any depth), five account types, freely extensible — the business
   adds "Founder A — Capital", "Founder B — Capital", "Shareholder Loan — Mr X" as ordinary
   accounts under an `EQUITY` or `LIABILITY` parent; only the well-known *hooks* automated flows
   need (AR control, AP control, inventory, …) carry a fixed `role`.
3. **`fiscal_year` / `fiscal_period`** (tables 2–3) + `FiscalYear` aggregate (generates its
   periods) + `FiscalCalendarService` + controller — create a year, list, close/reopen a period.
4. **`journal_entry` / `journal_line`** (tables 4–5, append-only) + `JournalEntry` aggregate
   (balance, ≥2 lines, postable accounts, one partner tag per line) + the deferred balance
   trigger + `PostingService` (post, reverse) + a manual-entry HTTP endpoint. `journal_line`
   carries spare analysis tags — `project_id`, `cost_center_id` (nullable, no module yet) and a
   free `dimensions jsonb` — so the ledger never needs migrating to slice reports a new way.
5. **`payment_allocation`** (table 6) — schema + `forbid_mutation()` only, no code.
6. **Published `accounting.api`**: `PostingService`, `LedgerQuery` (trial balance, account
   balance, entries by source doc, `accountFor(orgId, role)`), `CustomerExposureQuery`,
   `SupplierExposureQuery`.
7. **The opening-balance path** — `source_doc_type = 'OPENING_BALANCE'`: one balanced entry that
   loads a business's existing position when it adopts the system mid-life, every account's
   starting figure against Opening Balance Equity. No special code — it is an ordinary manual
   entry; it earns a named source-doc type and a worked walkthrough because it is the first thing
   a real onboarding does.
8. **Tests 3, 6, 7, 8** — all four belong here. Each test class builds its own chart of accounts
   and fiscal year with raw SQL (the codebase rule — a fixture the code under test built can
   agree with a bug), so they do not depend on any seed.

## Out of scope

- **`V11__seed_accounting.sql` — the starter chart of accounts + fiscal year — is deferred to
  just before `purchasing` (Phase 4).** It is a deployment convenience, not something the module
  or its tests need (the tests self-seed). Its one hard requirement is that `purchasing`/`sales`
  resolve accounts by `role` — so it must land before those modules, mapping every well-known
  role plus a standard chart (assets/liabilities/equity/income/expense, codes 1xxx–5xxx) and the
  fiscal year covering "now". Written once already and verified against `make fresh`; pulled back
  out pending that phase.
- **`payment_allocation` service/endpoint** — table only; writer arrives with `purchasing`/
  `sales` (see "Why").
- **`PERIOD_HAS_UNPOSTED_DOCUMENTS` enforcement on period close** — spec §9.4 requires it, but
  "unposted documents" means `purchasing`/`sales` drafts, which do not exist. The error code and
  the check point are defined; the query it needs lands with those modules. Recorded here, not
  silently skipped — same shape as plan 09's deferred "archive a warehouse holding stock".
- **Financial statement generation, multi-currency revaluation, tax-return prep, cost centres,
  budgets, consolidation, period-end accrual automation** — spec §9.1's explicit "Out of V1".
- **A tax engine** — `tax_code` (rate + accounts) already lives in `catalog`; documents snapshot
  the rate at document date (§9.7). Accounting just receives the VAT lines already computed.
- **Branch-scoped posting permissions** — all `AccountingPermission`s are `ORGANIZATION`-scoped in
  V1; `journal_entry.branch_id` is a reporting tag, not a scope. A branch-accountant refinement is
  a later change if a real need appears.
- **A `ValuationMethod` enum, FIFO, cost layers** — `CLAUDE.md`'s "do not" list; and valuation is
  `inventory`'s, not accounting's.
- **`fixed-assets` and `equity`/cap-table** — their own plans, after this one. See "Related
  modules" below. This plan only makes sure the ledger has the account roles and hooks they will
  post against (`FIXED_ASSETS`, `ACCUM_DEPRECIATION`, `DEPRECIATION_EXPENSE`, `SHARE_CAPITAL`,
  `SHARE_PREMIUM`, …), so neither needs a ledger migration when it lands.

## Schema — `V10__accounting.sql`

```sql
CREATE SCHEMA IF NOT EXISTS accounting;  -- declared in V1

-- ---------------------------------------------------------------- account
--
-- The chart of accounts. `code` is an immutable business key, unique per organization (two
-- companies both have a '1000'). `parent_id` gives an N-level hierarchy for reporting roll-up —
-- any depth, same-organization (checked in the service; a cross-org self-reference has no FK to
-- catch it — same pattern as catalog.product.parent_product_id). Only `is_postable` (leaf)
-- accounts receive journal lines; a parent is a heading, not a posting target.
--
-- `role` is a well-known *hook* an automated flow resolves — "the AR control account for this
-- org", "where a depreciation run posts accumulated depreciation". Nullable, unique per
-- organization where set. Most accounts have no role: "Founder A — Capital", "Founder B —
-- Capital", "Shareholder Loan — Mr X", "Delivery Van", "Rent" are all plain accounts under the
-- right parent, added freely by the business. The CHECK list is only the set of hooks the code
-- knows how to post to automatically; a new automated flow that needs a new hook adds a value to
-- it by migration. Per-founder capital accounts are NOT roles — there are N of them.

CREATE TABLE accounting.account
(
    id              uuid PRIMARY KEY     DEFAULT uuidv7(),
    organization_id uuid         NOT NULL,
    code            varchar(20)  NOT NULL,
    name            varchar(200) NOT NULL,
    account_type    varchar(20)  NOT NULL,
    normal_balance  varchar(10)  NOT NULL,
    parent_id       uuid         REFERENCES accounting.account (id),
    is_postable     boolean      NOT NULL DEFAULT true,
    role            varchar(40),
    status          varchar(20)  NOT NULL DEFAULT 'ACTIVE',

    created_at      timestamptz  NOT NULL DEFAULT now(),
    created_by      uuid,
    updated_at      timestamptz  NOT NULL DEFAULT now(),
    updated_by      uuid,
    version         bigint       NOT NULL DEFAULT 0,

    CONSTRAINT account_code_unique  UNIQUE (organization_id, code),
    CONSTRAINT account_role_unique  UNIQUE (organization_id, role),
    CONSTRAINT account_type_valid CHECK (account_type IN
        ('ASSET', 'LIABILITY', 'EQUITY', 'INCOME', 'EXPENSE')),
    CONSTRAINT account_normal_balance_valid CHECK (normal_balance IN ('DEBIT', 'CREDIT')),
    CONSTRAINT account_status_valid CHECK (status IN ('ACTIVE', 'ARCHIVED')),
    CONSTRAINT account_role_valid CHECK (role IS NULL OR role IN (
        -- operational hooks (purchasing / sales / inventory postings)
        'AR_CONTROL', 'AP_CONTROL', 'INVENTORY', 'GRNI', 'COGS',
        'SALES_REVENUE', 'VAT_INPUT', 'VAT_OUTPUT', 'BANK', 'CASH',
        'INVENTORY_GAIN', 'INVENTORY_LOSS',
        -- equity / owner hooks
        'SHARE_CAPITAL', 'SHARE_PREMIUM', 'RETAINED_EARNINGS', 'CURRENT_YEAR_EARNINGS',
        'DRAWINGS', 'SHAREHOLDER_LOAN', 'OPENING_BALANCE_EQUITY',
        -- fixed-asset hooks (the fixed-assets module's depreciation run posts here)
        'FIXED_ASSETS', 'ACCUM_DEPRECIATION', 'DEPRECIATION_EXPENSE'))
);
-- No cross-module FK to organization.organization (rule 4) — organization_id is a plain uuid,
-- existence validated in the service through OrganizationQuery. Same for fiscal_year and
-- journal_entry below.

CREATE INDEX account_org_status_idx ON accounting.account (organization_id, status);
-- A partial unique index would also do the role uniqueness; a plain UNIQUE with NULLs not
-- distinct is fine here because Postgres treats NULLs as distinct by default — many accounts
-- have no role, one account has each role.

-- ---------------------------------------------------------------- fiscal_year / fiscal_period
--
-- A year owns its periods. Years do not overlap within an organization (checked in the service;
-- an exclusion constraint is the belt half, added if a bypass ever matters). Twelve periods,
-- generated on creation, contiguous, covering the year exactly. A period is OPEN or CLOSED;
-- CLOSED is not terminal (reopen is a permissioned, audited action, §9.4).

CREATE TABLE accounting.fiscal_year
(
    id              uuid PRIMARY KEY     DEFAULT uuidv7(),
    organization_id uuid        NOT NULL,
    label           varchar(20) NOT NULL,          -- '2026-2027'
    starts_on       date        NOT NULL,
    ends_on         date        NOT NULL,
    status          varchar(20) NOT NULL DEFAULT 'OPEN',

    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      uuid,
    updated_at      timestamptz NOT NULL DEFAULT now(),
    updated_by      uuid,
    version         bigint      NOT NULL DEFAULT 0,

    CONSTRAINT fiscal_year_label_unique UNIQUE (organization_id, label),
    CONSTRAINT fiscal_year_status_valid CHECK (status IN ('OPEN', 'CLOSED')),
    CONSTRAINT fiscal_year_dates_ordered CHECK (ends_on > starts_on)
);

CREATE TABLE accounting.fiscal_period
(
    id             uuid PRIMARY KEY     DEFAULT uuidv7(),
    fiscal_year_id uuid        NOT NULL REFERENCES accounting.fiscal_year (id),
    period_no      smallint    NOT NULL,
    starts_on      date        NOT NULL,
    ends_on        date        NOT NULL,
    status         varchar(20) NOT NULL DEFAULT 'OPEN',
    closed_at      timestamptz,
    closed_by      uuid,
    version        bigint      NOT NULL DEFAULT 0,

    CONSTRAINT fiscal_period_no_unique UNIQUE (fiscal_year_id, period_no),
    CONSTRAINT fiscal_period_no_valid CHECK (period_no BETWEEN 1 AND 12),
    CONSTRAINT fiscal_period_status_valid CHECK (status IN ('OPEN', 'CLOSED')),
    CONSTRAINT fiscal_period_dates_ordered CHECK (ends_on >= starts_on)
);

CREATE INDEX fiscal_period_year_idx ON accounting.fiscal_period (fiscal_year_id, period_no);
CREATE INDEX fiscal_period_date_idx ON accounting.fiscal_period (starts_on, ends_on);

-- ---------------------------------------------------------------- journal_entry / journal_line
--
-- Append-only, the sole record of every posting (spec §9). occurred_at is the business posting
-- date (rule 9); created_at is when it was keyed. entry_no is gapless per fiscal year via
-- platform SequenceService. source_doc_type says what caused the entry: 'GRN', 'SUPPLIER_INVOICE',
-- 'SALES_INVOICE', 'PAYMENT' (from purchasing/sales, later); 'MANUAL' (an accountant's adjusting
-- entry); 'OPENING_BALANCE' (the one entry that loads a business's position on adoption);
-- 'REVERSAL' (a mirror entry). reversal_of_id points at the entry a REVERSAL reverses; the
-- original is never touched.

CREATE TABLE accounting.journal_entry
(
    id               uuid PRIMARY KEY     DEFAULT uuidv7(),
    entry_no         varchar(30)  NOT NULL,
    organization_id  uuid         NOT NULL,
    branch_id        uuid,
    fiscal_period_id uuid         NOT NULL REFERENCES accounting.fiscal_period (id),
    occurred_at      timestamptz  NOT NULL,
    source_doc_type  varchar(50)  NOT NULL,
    source_doc_id    uuid,
    reversal_of_id   uuid         REFERENCES accounting.journal_entry (id),
    memo             varchar(500),
    created_at       timestamptz  NOT NULL DEFAULT now(),
    created_by       uuid,

    CONSTRAINT journal_entry_no_unique UNIQUE (organization_id, entry_no),
    CONSTRAINT journal_entry_reversal_not_self CHECK (reversal_of_id IS NULL OR reversal_of_id <> id)
);

CREATE INDEX journal_entry_period_idx ON accounting.journal_entry (fiscal_period_id, occurred_at);
CREATE INDEX journal_entry_source_doc_idx ON accounting.journal_entry (source_doc_type, source_doc_id);
CREATE UNIQUE INDEX journal_entry_reversal_once_idx
    ON accounting.journal_entry (reversal_of_id) WHERE reversal_of_id IS NOT NULL;
    -- an entry can be reversed at most once

CREATE TABLE accounting.journal_line
(
    id               uuid PRIMARY KEY     DEFAULT uuidv7(),
    journal_entry_id uuid          NOT NULL REFERENCES accounting.journal_entry (id),
    line_no          smallint      NOT NULL,
    account_id       uuid          NOT NULL REFERENCES accounting.account (id),
    debit            numeric(19, 4) NOT NULL DEFAULT 0,
    credit           numeric(19, 4) NOT NULL DEFAULT 0,
    currency_code    char(3)       NOT NULL DEFAULT 'BDT',
    -- AR/AP subledger tags — at most one set (spec §9.5). A line against the AR control account
    -- with a customer_id IS the receivable for that customer; likewise AP with supplier_id.
    customer_id      uuid,
    supplier_id      uuid,
    -- Analysis dimensions, reserved. project_id / cost_center_id have no module yet (nullable,
    -- no FK, cross-module uuid). `dimensions` is a free key/value bag the posting caller may pass
    -- through — a fund, a campaign, a grant, a department — so a new way to slice the P&L never
    -- needs a ledger migration. Nothing in this slice writes a non-empty dimensions, but the
    -- column and the passthrough exist from day one.
    project_id       uuid,
    cost_center_id   uuid,
    dimensions       jsonb         NOT NULL DEFAULT '{}',
    description      varchar(500),

    CONSTRAINT journal_line_no_unique UNIQUE (journal_entry_id, line_no),
    CONSTRAINT journal_line_amounts_not_negative CHECK (debit >= 0 AND credit >= 0),
    -- exactly one side carries the amount, never both, never neither
    CONSTRAINT journal_line_debit_xor_credit CHECK ((debit = 0) <> (credit = 0)),
    -- a line is AR, or AP, or neither — never tagged with both a customer and a supplier
    CONSTRAINT journal_line_one_partner CHECK (
        NOT (customer_id IS NOT NULL AND supplier_id IS NOT NULL))
);

-- The AR/AP subledgers, and the single most important pair of indexes in the module (spec §9.5):
CREATE INDEX journal_line_ar_idx ON accounting.journal_line (account_id, customer_id)
    WHERE customer_id IS NOT NULL;
CREATE INDEX journal_line_ap_idx ON accounting.journal_line (account_id, supplier_id)
    WHERE supplier_id IS NOT NULL;
CREATE INDEX journal_line_entry_idx ON accounting.journal_line (journal_entry_id, line_no);
CREATE INDEX journal_line_account_idx ON accounting.journal_line (account_id);

-- Append-only guards (rule 3): same trigger as audit_log and stock_movement.
CREATE TRIGGER journal_entry_append_only BEFORE UPDATE OR DELETE ON accounting.journal_entry
    FOR EACH ROW EXECUTE FUNCTION platform.forbid_mutation();
CREATE TRIGGER journal_line_append_only BEFORE UPDATE OR DELETE ON accounting.journal_line
    FOR EACH ROW EXECUTE FUNCTION platform.forbid_mutation();

-- The balance invariant's database half (spec §9.3). A CHECK cannot sum across rows, so this is a
-- CONSTRAINT TRIGGER, DEFERRABLE INITIALLY DEFERRED — it fires once at COMMIT, after all of an
-- entry's lines are inserted, and raises if that entry's debits and credits differ or it has
-- fewer than two lines. The aggregate rejects the same thing earlier with a clean domain error;
-- this is the guarantee that a repair script or a future code path cannot bypass.
CREATE OR REPLACE FUNCTION accounting.assert_entry_balanced() RETURNS trigger
    LANGUAGE plpgsql AS $$
DECLARE
    d numeric(19,4);
    c numeric(19,4);
    n integer;
BEGIN
    SELECT COALESCE(sum(debit), 0), COALESCE(sum(credit), 0), count(*)
      INTO d, c, n
      FROM accounting.journal_line WHERE journal_entry_id = NEW.journal_entry_id;
    IF n < 2 THEN
        RAISE EXCEPTION 'journal entry % has % line(s); at least 2 are required',
            NEW.journal_entry_id, n USING ERRCODE = 'check_violation';
    END IF;
    IF d <> c THEN
        RAISE EXCEPTION 'journal entry % is unbalanced: debits % <> credits %',
            NEW.journal_entry_id, d, c USING ERRCODE = 'check_violation';
    END IF;
    RETURN NULL;
END;
$$;

CREATE CONSTRAINT TRIGGER journal_line_entry_balanced
    AFTER INSERT ON accounting.journal_line
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION accounting.assert_entry_balanced();

-- ---------------------------------------------------------------- payment_allocation
--
-- Which payment settled which invoice, and for how much (spec §9.5). Partial payments and one
-- payment across several invoices are not derivable from the ledger, so this earns its own
-- append-only table. NO service or endpoint in this slice — its writers are purchasing's
-- supplier-payment and sales' customer-receipt, which do not exist. The grain lands now so a
-- later migration does not touch real ledger data.

CREATE TABLE accounting.payment_allocation
(
    id                       uuid PRIMARY KEY      DEFAULT uuidv7(),
    payment_journal_entry_id uuid          NOT NULL REFERENCES accounting.journal_entry (id),
    invoice_journal_entry_id uuid          NOT NULL REFERENCES accounting.journal_entry (id),
    amount                   numeric(19, 4) NOT NULL,
    currency_code            char(3)       NOT NULL DEFAULT 'BDT',
    allocated_at             timestamptz   NOT NULL DEFAULT now(),
    allocated_by             uuid,

    CONSTRAINT payment_allocation_amount_positive CHECK (amount > 0),
    CONSTRAINT payment_allocation_distinct_entries
        CHECK (payment_journal_entry_id <> invoice_journal_entry_id)
);

CREATE INDEX payment_allocation_payment_idx ON accounting.payment_allocation (payment_journal_entry_id);
CREATE INDEX payment_allocation_invoice_idx ON accounting.payment_allocation (invoice_journal_entry_id);

CREATE TRIGGER payment_allocation_append_only BEFORE UPDATE OR DELETE ON accounting.payment_allocation
    FOR EACH ROW EXECUTE FUNCTION platform.forbid_mutation();
```

No cross-module FK anywhere in this schema (rule 4 / spec §7.1): `organization_id`, `branch_id`,
`customer_id`, `supplier_id`, `project_id`, `cost_center_id` are all plain `uuid`, existence
validated in the service through the owning module's published `api/query` where it can be
(`OrganizationQuery`/`BranchQuery`), and trusted from the posting caller where it cannot
(`customer_id`/`supplier_id` — `purchasing`/`sales` already validated them). FKs *within* the
schema — `journal_line → journal_entry`, `journal_line → account`, `journal_entry → fiscal_period`,
`fiscal_period → fiscal_year`, `account → account` — are kept: they are the cheapest correctness
mechanism and cost nothing inside one module.

## Aggregates and invariants

| Aggregate | Invariants (in the aggregate; DB twin where noted) |
|---|---|
| `Account` | `code` immutable, non-blank; `normalBalance` consistent with `accountType` (`ASSET`/`EXPENSE` → `DEBIT`, `LIABILITY`/`EQUITY`/`INCOME` → `CREDIT`) unless explicitly overridden at creation; a non-postable account may not be a leaf's parent-of-nothing forever, but **only postable accounts receive lines** — checked by `PostingService`, not here; archive refused while any journal line references it (deferred: needs a line query — the guard and `ACCOUNT_IN_USE` code are defined, the check lands with the first real posting volume, same as plan 09's warehouse-with-stock). |
| `FiscalYear` | `starts_on < ends_on`; on creation, generates exactly 12 contiguous `FiscalPeriod`s covering `[starts_on, ends_on]`, period 1 starting on `starts_on`; does not overlap another year in the same org (service check, `FISCAL_YEAR_OVERLAPS`). |
| `FiscalPeriod` | `close()` → `OPEN`→`CLOSED`, stamps `closed_at`/`closed_by`; refused if already closed (`PERIOD_ALREADY_CLOSED`) or if unposted documents exist in it (`PERIOD_HAS_UNPOSTED_DOCUMENTS` — deferred check). `reopen()` → `CLOSED`→`OPEN`, permissioned + audited; refused if already open. |
| `JournalEntry` | ≥ 2 lines (**aggregate and** deferred trigger); Σ debits = Σ credits to 4 dp (**aggregate and** deferred trigger); every line's `accountId` belongs to the same organization as the entry and `isPostable` (**aggregate**, needs the accounts loaded — `PostingService` fetches and passes them); each line has debit **xor** credit, both ≥ 0 (**aggregate and** DB `CHECK`); a line carries at most one of `customerId`/`supplierId` (**aggregate and** DB `CHECK`); the entry's `fiscalPeriodId` resolves to an `OPEN` period whose date range contains `occurredAt` (**aggregate**, period loaded by the service — `PERIOD_CLOSED` is 422, `Problem.UNPROCESSABLE`); immutable after construction — no `update`, ever. |
| `JournalEntry.reverse(occurredAt)` | produces a new `JournalEntry` with `reversalOfId` set, `sourceDocType = "REVERSAL"`, and every line's debit/credit swapped; refused if the original is itself a reversal (`CANNOT_REVERSE_A_REVERSAL`) or already reversed (`ALREADY_REVERSED` — DB `journal_entry_reversal_once_idx` is the twin). |

**Concurrency.** `entry_no` allocation serialises within `(org, series, fiscalYear)` via
`SequenceService`'s `SELECT ... FOR UPDATE` — a deliberate trade for gapless numbering (spec
§14.3, Q-1). Period close vs. a concurrent post into that period: the posting transaction reads
the `FiscalPeriod` row `FOR UPDATE` before checking its status, so a close that commits first
makes the post see `CLOSED` and fail `PERIOD_CLOSED`; a post that commits first makes the close
see... nothing to block on in this slice (no "unposted documents" yet), so it simply closes with
that entry already posted, which is correct. `@Version` on `FiscalPeriod` and `Account` for
ordinary edits.

## API surface

```
# chart of accounts
POST   /api/v1/accounts                 body {organizationId, code, name, accountType,
                                              normalBalance?, parentId?, isPostable?, role?}
GET    /api/v1/accounts/{id}
GET    /api/v1/accounts?organizationId=&status=
PUT    /api/v1/accounts/{id}            If-Match; body {name, parentId?, isPostable?, role?}
POST   /api/v1/accounts/{id}/archive
POST   /api/v1/accounts/{id}/activate

# fiscal calendar
POST   /api/v1/fiscal-years             body {organizationId, startsOn?}  -- startsOn defaults
                                        from organization.fiscal_year_start_month; 12 periods generated
GET    /api/v1/fiscal-years?organizationId=
GET    /api/v1/fiscal-years/{id}                       -- includes its periods
POST   /api/v1/fiscal-periods/{id}/close
POST   /api/v1/fiscal-periods/{id}/reopen

# journal — a manual adjusting entry by an accountant
POST   /api/v1/journal-entries          Idempotency-Key: <required> (rule 13)
       body {organizationId, branchId?, occurredAt, memo?,
             lines: [{accountId, debit, credit, customerId?, supplierId?, description?}]}
       -- 201, body the posted JournalEntryView with its entry_no and lines
GET    /api/v1/journal-entries/{id}
POST   /api/v1/journal-entries/{id}/reverse   Idempotency-Key: <required>
       body {occurredAt}  -- posts the mirror entry, returns it

# reads
GET    /api/v1/ledger/trial-balance?organizationId=&fiscalYearId=[&asOf=]
       -- one row per account with debit/credit totals and the net; the grand total must be zero
GET    /api/v1/ledger/accounts/{accountId}/balance?asOf=
GET    /api/v1/ledger/entries?sourceDocType=&sourceDocId=       -- document → entries traceability
```

Published `accounting.api`:

```java
// accounting.api.command
public interface PostingService {
    /** Posts a balanced entry. The caller (purchasing/sales, or the manual endpoint) has already
     *  decided the debits and credits — this validates balance, postable same-org accounts, and
     *  an open period, allocates entry_no, and writes entry + lines in one transaction. */
    JournalEntryView post(JournalCommand command);

    /** Posts the reversing mirror of an existing entry. */
    JournalEntryView reverse(UUID entryId, java.time.Instant occurredAt);
}

// accounting.api.query
public interface LedgerQuery {
    java.util.List<TrialBalanceRow> trialBalance(UUID organizationId, UUID fiscalYearId, java.time.Instant asOf);
    java.math.BigDecimal accountBalance(UUID accountId, java.time.Instant asOf);
    java.util.List<JournalEntryView> entriesForDocument(String sourceDocType, UUID sourceDocId);
    /** The account carrying a well-known role for an org, e.g. AR_CONTROL — how a document resolves
     *  where to post without hard-coding an account code. Empty if the org has not mapped it. */
    java.util.Optional<UUID> accountFor(UUID organizationId, AccountRole role);
}

public interface CustomerExposureQuery {
    /** Σ(debit − credit) on journal lines against the org's AR control account tagged with this
     *  customer — the outstanding receivable. The number sales' credit check reads. */
    java.math.BigDecimal outstandingReceivable(UUID customerId);
}

public interface SupplierExposureQuery {
    java.math.BigDecimal outstandingPayable(UUID supplierId);
}
```

`JournalCommand` (published, `accounting.api.command`): `organizationId`, `branchId?`,
`occurredAt`, `sourceDocType`, `sourceDocId?`, `memo?`, `List<JournalLineCommand> lines`;
`JournalLineCommand`: `accountId`, `debit`, `credit`, `customerId?`, `supplierId?`, `projectId?`,
`costCenterId?`, `dimensions?` (a `Map<String, Object>` passed straight through to the
`dimensions jsonb` column), `description?`. `AccountRole` (published enum,
`accounting.api.type`) mirrors the `account_role_valid` CHECK — so `sales`' credit check reads
`accountFor(orgId, AccountRole.AR_CONTROL)` rather than a hard-coded account code, and the future
`fixed-assets` module reads `AccountRole.ACCUM_DEPRECIATION`.

## Error codes

`AccountingError` (`ACCOUNTING.*`):

- `ACCOUNT_NOT_FOUND` (404), `ACCOUNT_CODE_TAKEN` (409), `ACCOUNT_ROLE_TAKEN` (409),
  `ACCOUNT_NOT_POSTABLE` (422 — a line names a non-leaf/non-postable account),
  `ACCOUNT_ORGANIZATION_MISMATCH` (422 — a line's account or the entry's `branchId` belongs to a
  different org than the entry), `ACCOUNT_PARENT_INVALID` (409 — shipped name for what this
  section originally called `ACCOUNT_PARENT_NOT_SAME_ORGANIZATION`; covers both wrong-org and a
  parent-cycle, not just the former), `ACCOUNT_ORGANIZATION_INACTIVE` (409 — added during
  implementation, not originally listed here: the organization named on create/activate does not
  exist or is archived), `ACCOUNT_IN_USE` (409 — archiving refused while any `journal_line`
  references the account; shipped in the definition-of-done pass, 2026-09-14, once `journal_line`
  existed to check against — see decision log), `PERIOD_LOCK_TIMEOUT` (409 — added 2026-09-14: the
  fiscal-period `FOR UPDATE` wait on post now has a bounded `lock_timeout` instead of blocking a
  stalled caller forever).
- `FISCAL_YEAR_OVERLAPS` (409), `FISCAL_YEAR_NOT_FOUND` (404), `FISCAL_PERIOD_NOT_FOUND` (404),
  `PERIOD_CLOSED` (422 — post into a closed period), `PERIOD_ALREADY_CLOSED` (409),
  `PERIOD_ALREADY_OPEN` (409), `PERIOD_HAS_UNPOSTED_DOCUMENTS` (409 — deferred check),
  `NO_PERIOD_FOR_DATE` (422 — `occurredAt` falls in no fiscal period of any year for the org).
- `JOURNAL_NOT_BALANCED` (422), `JOURNAL_TOO_FEW_LINES` (422),
  `JOURNAL_LINE_DEBIT_XOR_CREDIT` (400 — a line with both or neither),
  `JOURNAL_LINE_PARTNER_AMBIGUOUS` (400 — customer_id and supplier_id both set),
  `ENTRY_NOT_FOUND` (404), `ALREADY_REVERSED` (409), `CANNOT_REVERSE_A_REVERSAL` (409).

No code for an invalid `accountType`/`normalBalance`/`role` string — that is a 400 Bean Validation
failure backed by the DB `CHECK`, the same split `catalog`/`supplier`/`inventory` use.

## Permissions

`AccountingPermission`, scope `ORGANIZATION`:

- `ACCOUNTING.READ` — view the chart of accounts, fiscal calendar, journal entries, trial balance.
- `ACCOUNTING.MANAGE_ACCOUNTS` — create/rename/archive accounts, set roles, create fiscal years.
- `ACCOUNTING.POST` — post a manual journal entry, reverse one. (Spec §12.1's own worked example.)
- `ACCOUNTING.CLOSE_PERIOD` — close and reopen a fiscal period. (Also §12.1's example.) Reopen is
  audited via `AuditLog` on top of the permission check.

Published `api/query` methods do not check — module-to-module contract, caller already authorized
(same as every other module).

## Tests, and which of the nine they touch

- **Test 3 — trial balance exactly zero.** `AccountingLedgerIT`: seed a chart of accounts and a
  fiscal year with raw SQL, then post, through `PostingService`, the sequence a real company's
  first months look like — founding capital across three per-founder accounts (one 5-line entry),
  a mid-year new-investor entry (`Dr Bank / Cr Share Capital, Cr Share Premium`), an
  `OPENING_BALANCE` entry against Opening Balance Equity, a sale-shaped entry
  (`Dr AR / Cr Revenue, Cr VAT`), a receipt (`Dr Bank / Cr AR`), a manual depreciation-shaped
  entry — then assert `LedgerQuery.trialBalance` sums to exactly zero, each account's debit/credit
  totals match a hand computation, and each founder's capital account shows their stake. The full
  purchase→sale cycle version is test 9, Phase 4/5.
- `dimensions` passthrough: one entry posted with `dimensions = {"fund":"grant-2026"}` on a line;
  assert the `jsonb` round-trips and `trialBalance` is unaffected — the reserved analysis columns
  work from day one without a module behind them.
- **Test 7 — immutability.** `AccountingDatabaseIT`: raw-SQL `UPDATE` and `DELETE` on
  `journal_entry` and `journal_line` both fail with "append-only"; the row survives.
- **Test 8 — posting into a closed period is rejected.** `AccountingPostingIT`: create a year,
  close period 3, post an entry with `occurredAt` inside period 3 → `422 ACCOUNTING.PERIOD_CLOSED`;
  nothing written. Then reopen period 3, post again → `201`.
- `AccountRulesTest`, `FiscalYearRulesTest`, `JournalEntryRulesTest` — aggregate invariants, no
  DB: normal-balance/type consistency; 12-period generation (contiguous, covering, period 1 on
  `starts_on`); balance and ≥2-lines rejection with the numeric example; debit-xor-credit; one
  partner tag per line; reverse swaps every line and refuses a reversal-of-a-reversal.
- `AccountingDatabaseIT` also covers every DB twin by raw SQL bypassing the service: the deferred
  balance trigger (insert one unbalanced entry's lines, assert the **COMMIT** fails — the
  `DEFERRABLE INITIALLY DEFERRED` timing is the point), `journal_line_debit_xor_credit`,
  `journal_line_one_partner`, `journal_entry_reversal_once_idx`, `account_role_unique`,
  `fiscal_period_no_valid`.
- `AccountingApiIT` — the full HTTP surface: account CRUD + archive/activate, fiscal-year create
  (assert 12 periods came back), period close/reopen, manual journal POST (balanced → 201,
  unbalanced → 422, closed period → 422), reverse, trial-balance and account-balance reads,
  `Idempotency-Key` replay on the journal POST.
- `AccountingPublishedApiIT` — `PostingService.post`/`reverse`, `LedgerQuery.*`,
  `CustomerExposureQuery`/`SupplierExposureQuery` seeded with raw SQL: post AR lines for a
  customer, assert `outstandingReceivable` = Σ(debit−credit); same for a supplier and AP.
- `AccountingIsolationIT` — **test 6.** An `ORGANIZATION`-scoped caller for org A cannot read or
  post to org B's accounts/periods/entries by direct id; out-of-scope is 404, same code as absent.
- `SequenceServiceIT` — two threads incrementing one series get consecutive values, no gap, no
  duplicate; a fresh series starts at 1; `format` zero-pads with the prefix.

## How the human verifies it by hand

```bash
ORG=01900000-0000-7000-8000-000000000001   # seeded MAIN org
IDEM() { echo "-H Idempotency-Key:$(uuidgen)"; }

# NOTE: the starter-chart seed (V11) is deferred to Phase 4. Until then, create the accounts and a
# fiscal year first — a handful of POSTs to /api/v1/accounts (Bank, AR, Sales Revenue, VAT Output,
# Share Capital, Share Premium, Opening Balance Equity, an EQUITY parent) and one POST to
# /api/v1/fiscal-years. From here on the walkthrough assumes those exist.
curl -s "localhost:8080/api/v1/accounts?organizationId=$ORG" -H "Authorization: Bearer $ADMIN_TOKEN"
curl -s "localhost:8080/api/v1/fiscal-years?organizationId=$ORG" -H "Authorization: Bearer $ADMIN_TOKEN"
  # -> one year, 12 periods, all OPEN

BANK=$(curl -s ".../accounts?organizationId=$ORG" ... | jq -r '.[]|select(.role=="BANK").id')

# --- the company starts: three founders put in different amounts ---
# first, an account per founder under the Equity heading (they are ordinary accounts, no role)
FA=$(curl -s -X POST .../accounts -d '{"organizationId":"'$ORG'","code":"3010","name":"Founder A — Capital","accountType":"EQUITY","parentId":"'$EQUITY_PARENT'"}' | jq -r .id)
FB=$(...code 3011, "Founder B — Capital"...)
FC=$(...code 3012, "Founder C — Capital"...)

# A invests 500k cash, B a vehicle worth 300k in kind, C 200k cash — one entry
curl -s -X POST localhost:8080/api/v1/journal-entries $(IDEM) \
  -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' \
  -d '{"organizationId":"'$ORG'","occurredAt":"2026-07-01T09:00:00Z","sourceDocType":"MANUAL",
       "memo":"Founding capital",
       "lines":[{"accountId":"'$BANK'","debit":700000,"credit":0},
                {"accountId":"'$VEHICLES'","debit":300000,"credit":0},
                {"accountId":"'$FA'","debit":0,"credit":500000},
                {"accountId":"'$FB'","debit":0,"credit":300000},
                {"accountId":"'$FC'","debit":0,"credit":200000}]}'
  # -> 201. Trial balance still zero; each founder's capital account now shows their stake.

# --- a new investor arrives mid-year, pays 1,000,000 for shares nominally worth 600,000 ---
SC=$(...select(.role=="SHARE_CAPITAL")...)   ; SP=$(...select(.role=="SHARE_PREMIUM")...)
curl -s -X POST localhost:8080/api/v1/journal-entries $(IDEM) ... \
  -d '{"organizationId":"'$ORG'","occurredAt":"2026-11-15T10:00:00Z","sourceDocType":"MANUAL",
       "memo":"Series-A: Mr X",
       "lines":[{"accountId":"'$BANK'","debit":1000000,"credit":0},
                {"accountId":"'$SC'","debit":0,"credit":600000},
                {"accountId":"'$SP'","debit":0,"credit":400000}]}'

# --- onboarding a business that has already been running: load its opening position ---
OBE=$(...select(.role=="OPENING_BALANCE_EQUITY")...)
curl -s -X POST localhost:8080/api/v1/journal-entries $(IDEM) ... \
  -d '{"organizationId":"'$ORG'","occurredAt":"2026-07-01T00:00:00Z","sourceDocType":"OPENING_BALANCE",
       "memo":"Opening balances as at 2026-07-01",
       "lines":[{"accountId":"'$BANK'","debit":1250000,"credit":0},
                {"accountId":"'$INVENTORY'","debit":800000,"credit":0},
                {"accountId":"'$AP'","debit":0,"credit":300000,"supplierId":"'$SUP'"},
                {"accountId":"'$OBE'","debit":0,"credit":1750000}]}'
  # -> 201. From here the day-to-day entries carry on. Opening Balance Equity nets to zero once
  #    every account's opening figure is in.

# resolve the accounts a sale would hit
AR=$(curl -s ".../accounts?organizationId=$ORG" ... | jq -r '.[]|select(.role=="AR_CONTROL").id')
REV=$(...select(.role=="SALES_REVENUE")...)
VATOUT=$(...select(.role=="VAT_OUTPUT")...)

# a manual sale-shaped entry: Dr AR 115 / Cr Revenue 100, Cr VAT Output 15
curl -s -X POST localhost:8080/api/v1/journal-entries $(IDEM) \
  -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' \
  -d '{"organizationId":"'$ORG'","occurredAt":"2026-09-10T10:00:00Z","memo":"test sale",
       "lines":[{"accountId":"'$AR'","debit":115,"credit":0,"customerId":"'$SOME_CUSTOMER'"},
                {"accountId":"'$REV'","debit":0,"credit":100},
                {"accountId":"'$VATOUT'","debit":0,"credit":15}]}'
  # -> 201, entry_no like JE-2026-000001

# unbalanced — Dr 115 / Cr 100 only
curl -s -X POST localhost:8080/api/v1/journal-entries $(IDEM) ... \
  -d '{...,"lines":[{"accountId":"'$AR'","debit":115,"credit":0},
                    {"accountId":"'$REV'","debit":0,"credit":100}]}'
  # -> 422 ACCOUNTING.JOURNAL_NOT_BALANCED

# trial balance — must be exactly zero
curl -s ".../ledger/trial-balance?organizationId=$ORG&fiscalYearId=$FY" -H "Authorization: Bearer $ADMIN_TOKEN"
  # -> rows per account; grand total debit == grand total credit

# close the current period, then try to post into it
PERIOD=$(curl -s ".../fiscal-years/$FY" ... | jq -r '.periods[]|select(.periodNo==3).id')
curl -s -X POST localhost:8080/api/v1/fiscal-periods/$PERIOD/close -H "Authorization: Bearer $ADMIN_TOKEN"
curl -s -X POST localhost:8080/api/v1/journal-entries $(IDEM) ... \
  -d '{...,"occurredAt":"<a date inside period 3>",...balanced lines...}'
  # -> 422 ACCOUNTING.PERIOD_CLOSED

# reverse the first entry
curl -s -X POST localhost:8080/api/v1/journal-entries/$ENTRY_ID/reverse $(IDEM) ... \
  -d '{"occurredAt":"2026-09-10T11:00:00Z"}'
  # -> 201, a mirror entry; trial balance still zero; reversing it again -> 409 ALREADY_REVERSED

# the append-only guard, bypassing the service
psql -c "UPDATE accounting.journal_line SET debit = 999 WHERE id = '<some line>';"
  # -> ERROR: append-only

# the deferred balance trigger, bypassing the aggregate
psql <<'SQL'
BEGIN;
INSERT INTO accounting.journal_entry (entry_no, organization_id, fiscal_period_id, occurred_at, source_doc_type)
  VALUES ('X-1', '01900000-0000-7000-8000-000000000001', '<period>', now(), 'TEST') RETURNING id \gset
INSERT INTO accounting.journal_line (journal_entry_id, line_no, account_id, debit, credit)
  VALUES (:'id', 1, '<account>', 100, 0);
COMMIT;   -- <- ERROR here, at COMMIT: journal entry ... is unbalanced
SQL
```

## Related modules — their own plans, after this one

The ledger above already records every money effect of both. What they add is a *workflow* and a
*register*; each posts into or references the ledger and does not change it.

| Module | What it is, in plain terms | Where it touches the ledger | When |
|---|---|---|---|
| **`fixed-assets`** (plan 12 or thereabouts) | A register of every large thing the business owns — vehicles, machines, fit-out — with cost, acquisition date and a depreciation method/rate. A scheduled "depreciation run" each period works out the value drop and posts it. Also handles disposals (sell/scrap) and revaluation. Every mid/large ERP keeps this separate (SAP "AA", Oracle "FA"). | Reads `accountFor(org, FIXED_ASSETS / ACCUM_DEPRECIATION / DEPRECIATION_EXPENSE)`; posts `Dr Depreciation Expense / Cr Accumulated Depreciation` via `PostingService` each period; on disposal, posts the gain/loss. | Small (~few days). Slot around Phase 4. |
| **`equity` / cap-table** (later, optional) | A register of *ownership* — each founder and investor, how much they contributed, when, at what valuation, and the resulting percentage. Recalculates everyone's % when a new investor joins or shares transfer. Not double-entry; it is a share register. Small businesses keep this in a spreadsheet; dedicated tools (Carta) do it for larger ones. | Reads the equity journal entries (the money side is already in the ledger — `SHARE_CAPITAL`, `SHARE_PREMIUM`, the per-founder capital accounts). Adds the ownership-% layer on top; posts nothing itself. | Later. Build it if outside investors are genuinely expected and the cap table needs to live in the system. |

Neither is required for the ledger to be complete or correct. This plan only ensures the account
roles they will post against exist from day one, so neither needs a ledger migration when it lands.

## Open questions

| # | Question | Resolution stance |
|---|---|---|
| Q-1 | Gapless vs. gapped document numbering (Bangladesh VAT). | `SequenceService.next` is gapless by construction. If an accountant confirms gaps are permitted for a series, that series moves to a Postgres sequence — no schema change. Blocks nothing in this plan. |
| — | Should a `journal_entry` require a `branch_id`, or is org-level fine? | Nullable in V1: an opening-balance or a group-level adjustment has no branch. `purchasing`/`sales` will always set it from their document. Revisit only if a report needs every entry branch-attributed. |
| — | `RETAINED_EARNINGS` role and year-end close (rolling P&L into equity). | Role reserved in the CHECK; the year-end close *process* is spec §9.1's out-of-scope "period-end accrual automation" cousin and is not built here. A manual closing entry works in the meantime. |
| — | `document_sequence.branch_id` used as a generic scope id. | Accepted for V1; cosmetic column rename is a later cleanup. `SequenceService` javadoc documents it. |
