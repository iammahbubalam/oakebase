-- Accounting — the general ledger. Plan: docs/plans/10-accounting.md
--
-- One append-only notebook: every money effect is one balanced entry (Σ debits = Σ credits).
-- That structure records the whole life of a company — founder capital, in-kind contributions,
-- a mid-life investor at a premium, an owner loan, CapEx, trading, drawings, year-end — as
-- ordinary entries against a freely extensible chart of accounts. Robustness is a small strict
-- core, not a feature per scenario.
--
-- No cross-module FK (rule 4 / spec §7.1): organization_id, location_id, org_unit_id, customer_id,
-- supplier_id, project_id are plain uuid, validated in the service where possible and trusted
-- from the posting caller where not. FKs WITHIN this schema are kept — cheapest correctness.

CREATE SCHEMA IF NOT EXISTS accounting;  -- declared in V1

-- Needed for the fiscal_year exclusion constraint below: a GiST index over a plain equality
-- column (organization_id) plus a range overlap needs btree_gist's operator class support for
-- equality inside a GiST index. Standard Postgres contrib extension, not third-party.
CREATE EXTENSION IF NOT EXISTS btree_gist;

-- ---------------------------------------------------------------- account
--
-- The chart of accounts. `code` is an immutable business key, unique per organization. `parent_id`
-- gives an N-level hierarchy for reporting roll-up, same-organization (checked in the service — a
-- cross-org self-reference has no FK to catch it, same pattern as catalog.product). Only
-- `is_postable` leaves receive journal lines; a parent is a heading.
--
-- `role` is a well-known hook an automated flow resolves ("the AR control account for this org").
-- Nullable, unique per organization where set. Most accounts have no role — "Founder A — Capital",
-- "Shareholder Loan — Mr X", "Delivery Van", "Rent" are plain accounts under the right parent.
-- The CHECK list is only the hooks the code posts to automatically; a new automated flow that
-- needs a new hook adds a value by migration.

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
    -- Who may post here by hand (core plan 43, X0). SYSTEM_ONLY: only the flow that owns the account posts to it, so
    -- the sub-ledger (AR / AP) and the stock ledger stay whole. The trigger below sets it from the role; a writer may
    -- tighten it but nothing loosens it. The flag is the database's; the refusals are made by the manual journal path
    -- and the posting engine.
    posting_restriction varchar(20) NOT NULL DEFAULT 'ANY',
    status          varchar(20)  NOT NULL DEFAULT 'ACTIVE',

    created_at      timestamptz  NOT NULL DEFAULT now(),
    created_by      uuid,
    updated_at      timestamptz  NOT NULL DEFAULT now(),
    updated_by      uuid,
    version         bigint       NOT NULL DEFAULT 0,

    CONSTRAINT account_code_unique UNIQUE (organization_id, code),
    CONSTRAINT account_role_unique UNIQUE (organization_id, role),
    CONSTRAINT account_type_valid CHECK (account_type IN
        ('ASSET', 'LIABILITY', 'EQUITY', 'INCOME', 'EXPENSE')),
    CONSTRAINT account_normal_balance_valid CHECK (normal_balance IN ('DEBIT', 'CREDIT')),
    CONSTRAINT account_status_valid CHECK (status IN ('ACTIVE', 'ARCHIVED')),
    CONSTRAINT account_posting_restriction_valid CHECK (posting_restriction IN ('ANY', 'SYSTEM_ONLY')),
    CONSTRAINT account_role_valid CHECK (role IS NULL OR role IN (
        -- operational hooks (purchasing / sales / inventory postings)
        'AR_CONTROL', 'AP_CONTROL', 'INVENTORY', 'GRNI', 'COGS',
        'SALES_REVENUE', 'VAT_INPUT', 'VAT_OUTPUT', 'BANK', 'CASH',
        'INVENTORY_GAIN', 'INVENTORY_LOSS',
        -- equity / owner hooks
        'SHARE_CAPITAL', 'SHARE_PREMIUM', 'RETAINED_EARNINGS', 'CURRENT_YEAR_EARNINGS',
        'DRAWINGS', 'SHAREHOLDER_LOAN', 'OPENING_BALANCE_EQUITY',
        -- fixed-asset hooks (the future fixed-assets module's depreciation run posts here)
        'FIXED_ASSETS', 'ACCUM_DEPRECIATION', 'DEPRECIATION_EXPENSE'))
);

-- The control accounts are system-only, and stay so. This guarantees the flag behind AccountRole.isControl(): a raw
-- INSERT or UPDATE cannot leave a control account unflagged, and re-mapping the role away (to post by hand, then map
-- it back) cannot loosen what was once tight. It does not itself refuse a posting - ManualJournalService and
-- LedgerAccount.requirePostableFrom do. Keep the role list in lockstep with the enum - a
-- test inserts every role and compares.
CREATE FUNCTION accounting.keep_control_accounts_system_only() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    IF NEW.role IN ('AR_CONTROL', 'AP_CONTROL', 'INVENTORY', 'GRNI', 'VAT_INPUT', 'VAT_OUTPUT') THEN
        NEW.posting_restriction := 'SYSTEM_ONLY';
    ELSIF TG_OP = 'UPDATE' THEN
        -- OLD does not exist on INSERT, so it is read only here, never in the same expression as TG_OP.
        IF OLD.posting_restriction = 'SYSTEM_ONLY' THEN
            NEW.posting_restriction := 'SYSTEM_ONLY';
        END IF;
    END IF;
    RETURN NEW;
END
$$;

CREATE TRIGGER account_keep_system_only
    BEFORE INSERT OR UPDATE
    ON accounting.account
    FOR EACH ROW
EXECUTE FUNCTION accounting.keep_control_accounts_system_only();

CREATE INDEX account_org_status_idx ON accounting.account (organization_id, status);
CREATE INDEX account_parent_idx ON accounting.account (parent_id) WHERE parent_id IS NOT NULL;

COMMENT ON COLUMN accounting.account.role IS
    'A well-known posting hook an automated flow resolves via LedgerQuery.accountFor. NULL for an '
        'ordinary account. Per-founder capital accounts are ordinary — there are N of them.';

-- ---------------------------------------------------------------- fiscal_year / fiscal_period
--
-- A year owns its periods. Years do not overlap within an organization (service check). Twelve
-- periods, generated on creation, contiguous, covering the year exactly. A period is OPEN or
-- CLOSED; CLOSED is not terminal — reopen is a permissioned, audited action (§9.4).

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
    CONSTRAINT fiscal_year_dates_ordered CHECK (ends_on > starts_on),
    -- FiscalCalendarService.createYear checks this in the application layer first (a clean
    -- FISCAL_YEAR_OVERLAPS), but that check is read-then-write with no lock — two concurrent
    -- creates can both pass it. Without this, two overlapping years can exist, and
    -- FiscalPeriodRepository.lockForOrganizationAndDate then matches more than one row for any
    -- date in the overlap, which Optional<FiscalPeriod> cannot represent — every post into that
    -- range 500s. The exclusion constraint is the bypass-proof twin, the same role the deferred
    -- balance trigger plays for journal_entry.
    CONSTRAINT fiscal_year_no_overlap EXCLUDE USING gist (
        organization_id WITH =,
        daterange(starts_on, ends_on, '[]') WITH &&
    )
);

CREATE INDEX fiscal_year_org_idx ON accounting.fiscal_year (organization_id, starts_on);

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
-- date (rule 9); created_at is when it was keyed. entry_no is gapless per fiscal year via the
-- platform SequenceService. source_doc_type says what caused it: 'GRN', 'SUPPLIER_INVOICE',
-- 'SALES_INVOICE', 'PAYMENT' (purchasing/sales, later); 'MANUAL' (an accountant's adjusting
-- entry); 'OPENING_BALANCE' (the one entry that loads a business's position on adoption);
-- 'REVERSAL' (a mirror entry). reversal_of_id points at the entry a REVERSAL reverses; the
-- original is never touched.

CREATE TABLE accounting.journal_entry
(
    id               uuid PRIMARY KEY     DEFAULT uuidv7(),
    entry_no         varchar(30)  NOT NULL,
    organization_id  uuid         NOT NULL,
    fiscal_period_id uuid         NOT NULL REFERENCES accounting.fiscal_period (id),
    occurred_at      timestamptz  NOT NULL,
    source_doc_type  varchar(50)  NOT NULL,
    source_doc_id    uuid,
    reversal_of_id   uuid         REFERENCES accounting.journal_entry (id),
    memo             varchar(500),
    -- What kind of entry this is, so a report can show "before / after audit adjustments" or leave closing entries
    -- out without matching on source_doc_type strings. NORMAL unless a flow says otherwise: OPENING is derived by the
    -- aggregate from the opening source types today; ACCRUAL, AUTO_REVERSAL, AUDIT_ADJUSTMENT and YEAR_END_CLOSE are
    -- set by core plans 41 (close) and 43 (X7).
    entry_kind       varchar(30)  NOT NULL DEFAULT 'NORMAL',
    -- Which posting template (and which version of it) produced the entry - core plan 43, X1. Both or neither: an
    -- entry cannot say a version without saying the template. NULL for manual entries and until X1 fills them.
    posting_template_key     varchar(100),
    posting_template_version integer,
    created_at       timestamptz  NOT NULL DEFAULT now(),
    created_by       uuid,

    CONSTRAINT journal_entry_no_unique UNIQUE (organization_id, entry_no),
    CONSTRAINT journal_entry_kind_valid CHECK (entry_kind IN
        ('NORMAL', 'ACCRUAL', 'AUTO_REVERSAL', 'AUDIT_ADJUSTMENT', 'YEAR_END_CLOSE', 'OPENING')),
    CONSTRAINT journal_entry_template_pair CHECK ((posting_template_key IS NULL) = (posting_template_version IS NULL)),
    CONSTRAINT journal_entry_reversal_not_self CHECK (reversal_of_id IS NULL OR reversal_of_id <> id)
);

CREATE INDEX journal_entry_period_idx ON accounting.journal_entry (fiscal_period_id, occurred_at);
CREATE INDEX journal_entry_org_occurred_idx ON accounting.journal_entry (organization_id, occurred_at);
CREATE INDEX journal_entry_source_doc_idx ON accounting.journal_entry (source_doc_type, source_doc_id);
-- an entry can be reversed at most once
CREATE UNIQUE INDEX journal_entry_reversal_once_idx
    ON accounting.journal_entry (reversal_of_id) WHERE reversal_of_id IS NOT NULL;

CREATE TABLE accounting.journal_line
(
    id               uuid PRIMARY KEY      DEFAULT uuidv7(),
    journal_entry_id uuid           NOT NULL REFERENCES accounting.journal_entry (id),
    line_no          smallint       NOT NULL,
    -- The entry's occurred_at, always filled in by the journal_line_occurred_at trigger below - never trusted from
    -- the writer, so it cannot drift from its entry (both rows are append-only). It cannot be added later - a
    -- backfill is an UPDATE on an append-only table - and it is what makes "income by shop this month" an index range scan on the lines
    -- alone, and a fiscal-year partitioning of this table a migration rather than a redesign (spec 7.4).
    occurred_at      timestamptz    NOT NULL,
    account_id       uuid           NOT NULL REFERENCES accounting.account (id),
    debit            numeric(19, 4) NOT NULL DEFAULT 0,
    credit           numeric(19, 4) NOT NULL DEFAULT 0,
    currency_code    varchar(3)     NOT NULL DEFAULT 'BDT',
    -- AR/AP subledger tags — at most one set (spec §9.5). A line against the AR control account
    -- with a customer_id IS the receivable for that customer.
    customer_id      uuid,
    supplier_id      uuid,
    -- Where and who, stamped as they were when the line was posted (core plan 25, rule 19): this table is
    -- append-only, so a dimension left out now can never be added later. location_id is the place the
    -- business happened (a shop, a depot); org_unit_id is the org unit that answered for it - the
    -- location's effective unit unless the poster named another. Plain uuids, no foreign key
    -- (cross-module); both nullable (a head-office adjustment belongs to no place). Profit by shop and
    -- cost by region are one GROUP BY on these two columns - only the tag is carried, cost-centre
    -- reporting stays deferred.
    location_id      uuid,
    org_unit_id      uuid,
    -- Analysis dimensions, reserved. project_id has no module yet. `dimensions` is a free key/value
    -- bag the posting caller may pass through, so a new way to slice the P&L never needs a ledger
    -- migration.
    project_id       uuid,
    dimensions       jsonb          NOT NULL DEFAULT '{}',
    description      varchar(500),
    -- ---- Columns added ahead of their users (core plan 43, X0). This table is append-only, so a column left out now
    -- can never be back-filled (rule 19); every one is nullable, set at insert only, and read by the plan named.
    --
    -- The amount as it was in the document's own currency, and the rate that produced debit / credit (multi-currency,
    -- a deferred plan). All four or none; the sides must agree with debit / credit.
    transaction_currency  varchar(3),
    transaction_debit     numeric(19, 4),
    transaction_credit    numeric(19, 4),
    exchange_rate         numeric(19, 10),
    -- The tax code and the amount the tax was computed on (the VAT engine, a deferred plan). A base needs its code.
    tax_code_id           uuid,
    tax_base              numeric(19, 4),
    -- When a receivable / payable line falls due; instalments are several lines (core plan 43, X3). Only on a line that
    -- names a party.
    due_on                date,
    -- Anyone the business has money dealings with outside sales and purchases (core plan 41, F2c).
    related_party_id      uuid,
    -- The universal party reference (architecture 04, E3): who the line is with, whatever kind of party. Filled from
    -- customer_id / supplier_id by the journal_line_party trigger - never trusted from a writer - until the typed
    -- columns are retired. Values widen with the parties the system learns (F2c adds RELATED_PARTY).
    party_type            varchar(20),
    party_id              uuid,
    -- The account-determination rule that chose this line's account (core plan 43, X1), so a line can say why it
    -- posted where it did.
    determination_rule_id uuid,

    CONSTRAINT journal_line_no_unique UNIQUE (journal_entry_id, line_no),
    CONSTRAINT journal_line_amounts_not_negative CHECK (debit >= 0 AND credit >= 0),
    -- exactly one side carries the amount, never both, never neither
    CONSTRAINT journal_line_debit_xor_credit CHECK ((debit = 0) <> (credit = 0)),
    -- a line is AR, or AP, or neither — never tagged with both a customer and a supplier
    CONSTRAINT journal_line_one_partner CHECK (
        NOT (customer_id IS NOT NULL AND supplier_id IS NOT NULL)),
    CONSTRAINT journal_line_foreign_amount CHECK (
        (transaction_currency IS NULL AND transaction_debit IS NULL AND transaction_credit IS NULL
            AND exchange_rate IS NULL)
        OR (transaction_currency IS NOT NULL AND transaction_debit IS NOT NULL AND transaction_credit IS NOT NULL
            AND exchange_rate IS NOT NULL AND exchange_rate > 0
            AND transaction_debit >= 0 AND transaction_credit >= 0
            AND (transaction_debit = 0) <> (transaction_credit = 0)
            AND (transaction_debit = 0) = (debit = 0))),
    CONSTRAINT journal_line_tax_base_needs_code CHECK (tax_base IS NULL OR tax_code_id IS NOT NULL),
    CONSTRAINT journal_line_party_pair CHECK ((party_type IS NULL) = (party_id IS NULL)),
    CONSTRAINT journal_line_party_type_valid CHECK (party_type IS NULL OR party_type IN ('CUSTOMER', 'SUPPLIER')),
    CONSTRAINT journal_line_due_needs_party CHECK (due_on IS NULL OR party_id IS NOT NULL)
);

-- The AR/AP subledgers — the single most important pair of indexes in the module (spec §9.5):
CREATE INDEX journal_line_ar_idx ON accounting.journal_line (account_id, customer_id)
    WHERE customer_id IS NOT NULL;
CREATE INDEX journal_line_ap_idx ON accounting.journal_line (account_id, supplier_id)
    WHERE supplier_id IS NOT NULL;
-- One party's lines on a control account, whatever kind of party it is - what the open-item reads filter by (core plan 43,
-- X3b). The two typed indexes above stay until the typed columns are retired.
CREATE INDEX journal_line_party_idx ON accounting.journal_line (account_id, party_type, party_id)
    WHERE party_id IS NOT NULL;
CREATE INDEX journal_line_account_idx ON accounting.journal_line (account_id);
-- Profit by shop / cost by region: group a slice of lines by account (core plan 25).
CREATE INDEX journal_line_location_idx ON accounting.journal_line (location_id, occurred_at DESC, journal_entry_id DESC)
    WHERE location_id IS NOT NULL;
CREATE INDEX journal_line_org_unit_idx ON accounting.journal_line (org_unit_id, occurred_at DESC, journal_entry_id DESC)
    WHERE org_unit_id IS NOT NULL;

CREATE FUNCTION accounting.stamp_line_occurred_at() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    SELECT occurred_at INTO NEW.occurred_at FROM accounting.journal_entry WHERE id = NEW.journal_entry_id;
    RETURN NEW;
END
$$;

CREATE TRIGGER journal_line_occurred_at
    BEFORE INSERT
    ON accounting.journal_line
    FOR EACH ROW
EXECUTE FUNCTION accounting.stamp_line_occurred_at();

-- The universal party reference follows the typed tags, always: whoever posts a customer_id or supplier_id gets the
-- matching party_type / party_id, with no code path able to forget. A line that names neither keeps whatever party the
-- writer gave (the parties that have no typed column).
CREATE FUNCTION accounting.stamp_line_party() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    IF NEW.customer_id IS NOT NULL THEN
        NEW.party_type := 'CUSTOMER';
        NEW.party_id := NEW.customer_id;
    ELSIF NEW.supplier_id IS NOT NULL THEN
        NEW.party_type := 'SUPPLIER';
        NEW.party_id := NEW.supplier_id;
    END IF;
    RETURN NEW;
END
$$;

CREATE TRIGGER journal_line_party
    BEFORE INSERT
    ON accounting.journal_line
    FOR EACH ROW
EXECUTE FUNCTION accounting.stamp_line_party();

-- Append-only guards (rule 3): the same trigger as audit_log and stock_movement.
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
    d numeric(19, 4);
    c numeric(19, 4);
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

COMMENT ON FUNCTION accounting.assert_entry_balanced() IS
    'Deferred constraint-trigger body fired per journal_line insert: at COMMIT, an entry that has '
        'ANY lines must have >= 2 of them and balanced debits/credits. It cannot see an entry '
        'with ZERO lines at all -- an AFTER INSERT ON journal_line trigger never fires for a '
        'journal_entry row with no lines. assert_entry_has_lines() below is the twin that closes '
        'that gap. Together they are the bypass-proof half of the balance invariant (spec §9.3); '
        'the JournalEntry aggregate enforces the same earlier with a clean domain error.';

CREATE CONSTRAINT TRIGGER journal_line_entry_balanced
    AFTER INSERT ON accounting.journal_line
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION accounting.assert_entry_balanced();

-- The zero-line case assert_entry_balanced() structurally cannot catch (see its COMMENT above):
-- a journal_entry header inserted with no lines at all never fires a journal_line trigger.
CREATE OR REPLACE FUNCTION accounting.assert_entry_has_lines() RETURNS trigger
    LANGUAGE plpgsql AS $$
DECLARE
    n integer;
BEGIN
    SELECT count(*) INTO n FROM accounting.journal_line WHERE journal_entry_id = NEW.id;
    IF n < 2 THEN
        RAISE EXCEPTION 'journal entry % has % line(s); at least 2 are required',
            NEW.id, n USING ERRCODE = 'check_violation';
    END IF;
    RETURN NULL;
END;
$$;

COMMENT ON FUNCTION accounting.assert_entry_has_lines() IS
    'Deferred constraint-trigger body fired per journal_entry insert: catches the entry that has '
        'zero (or, redundantly with assert_entry_balanced(), one) line at COMMIT.';

CREATE CONSTRAINT TRIGGER journal_entry_has_lines
    AFTER INSERT ON accounting.journal_entry
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION accounting.assert_entry_has_lines();

-- ---------------------------------------------------------------- allocation
--
-- Which money closed which receivable or payable, and for how much (spec 9.5, core plan 43 X3). It matches two *open
-- items* - journal lines on a receivable / payable control account that name a party: one debit item against one credit
-- item of the SAME party and the SAME control account, for an amount. A customer invoice is a debit item and a receipt a
-- credit item; a supplier bill is a credit item and a payment a debit item. So one payment can close several invoices,
-- several payments can close one invoice, and money paid ahead of any invoice is simply a credit item with nothing
-- matched yet. An allocation moves no money and posts nothing: it is pure matching, and it is explicit - nothing here is
-- ever created by itself.
--
-- Append-only (rule 3). Undoing a match is a compensating UNAPPLY row that repeats the APPLY row it undoes, in full, and
-- there is at most one per APPLY. The outstanding of an item is never stored (rule 1): it is the item's amount minus the
-- live allocations on it (live_allocation below).
--
-- The database is the second guard of every rule the service checks first: the deferred trigger below re-checks, at
-- COMMIT, that both lines are on the control account and name the party, that a debit item is a debit line and a credit
-- item a credit line, and that no line is ever allocated for more than it carries - after taking the row locks that make
-- two concurrent writers see each other.

CREATE TABLE accounting.allocation
(
    id                uuid PRIMARY KEY      DEFAULT uuidv7(),
    organization_id   uuid           NOT NULL,
    party_type        varchar(20)    NOT NULL,
    party_id          uuid           NOT NULL,
    control_account_id uuid          NOT NULL REFERENCES accounting.account (id),
    debit_line_id     uuid           NOT NULL REFERENCES accounting.journal_line (id),
    credit_line_id    uuid           NOT NULL REFERENCES accounting.journal_line (id),
    amount            numeric(19, 4) NOT NULL,
    currency_code     varchar(3)     NOT NULL DEFAULT 'BDT',
    kind              varchar(10)    NOT NULL DEFAULT 'APPLY',
    unapply_of_id     uuid           REFERENCES accounting.allocation (id),
    allocated_at      timestamptz    NOT NULL DEFAULT now(),
    allocated_by      uuid,

    CONSTRAINT allocation_amount_positive CHECK (amount > 0),
    CONSTRAINT allocation_distinct_lines CHECK (debit_line_id <> credit_line_id),
    CONSTRAINT allocation_kind_valid CHECK (kind IN ('APPLY', 'UNAPPLY')),
    CONSTRAINT allocation_unapply_pair CHECK ((kind = 'UNAPPLY') = (unapply_of_id IS NOT NULL)),
    CONSTRAINT allocation_party_type_valid CHECK (party_type IN ('CUSTOMER', 'SUPPLIER'))
);

-- an allocation is undone at most once
CREATE UNIQUE INDEX allocation_unapply_once_idx ON accounting.allocation (unapply_of_id) WHERE unapply_of_id IS NOT NULL;
CREATE INDEX allocation_debit_line_idx ON accounting.allocation (debit_line_id);
CREATE INDEX allocation_credit_line_idx ON accounting.allocation (credit_line_id);
CREATE INDEX allocation_party_idx ON accounting.allocation (organization_id, party_type, party_id);
CREATE INDEX allocation_account_idx ON accounting.allocation (control_account_id);

CREATE TRIGGER allocation_append_only BEFORE UPDATE OR DELETE ON accounting.allocation
    FOR EACH ROW EXECUTE FUNCTION platform.forbid_mutation();

CREATE FUNCTION accounting.assert_allocation_sound() RETURNS trigger
    LANGUAGE plpgsql AS
$$
DECLARE
    d       accounting.journal_line;
    c       accounting.journal_line;
    owner   uuid;
    origin  accounting.allocation;
    net_d   numeric(19, 4);
    net_c   numeric(19, 4);
BEGIN
    -- Take both row locks, in id order, BEFORE reading what is already allocated: a writer that waits here then reads the
    -- other's committed rows (each statement of this function takes a fresh snapshot). Locking a journal_line row is not an
    -- UPDATE, so the append-only guard does not fire. FOR NO KEY UPDATE, not FOR UPDATE: every transaction that inserted an
    -- allocation already holds FOR KEY SHARE on these rows (the foreign keys), and FOR UPDATE conflicts with that - two
    -- racing commits would each wait for the other's key-share lock and deadlock. NO KEY UPDATE conflicts only with itself.
    PERFORM 1 FROM accounting.journal_line WHERE id IN (NEW.debit_line_id, NEW.credit_line_id) ORDER BY id FOR NO KEY UPDATE;
    SELECT * INTO d FROM accounting.journal_line WHERE id = NEW.debit_line_id;
    SELECT * INTO c FROM accounting.journal_line WHERE id = NEW.credit_line_id;

    IF d.debit = 0 OR c.credit = 0 THEN
        RAISE EXCEPTION 'allocation %: the debit item must be a debit line and the credit item a credit line', NEW.id;
    END IF;
    IF d.account_id <> NEW.control_account_id OR c.account_id <> NEW.control_account_id THEN
        RAISE EXCEPTION 'allocation %: both items must be on the control account %', NEW.id, NEW.control_account_id;
    END IF;
    IF d.party_type IS DISTINCT FROM NEW.party_type OR d.party_id IS DISTINCT FROM NEW.party_id
        OR c.party_type IS DISTINCT FROM NEW.party_type OR c.party_id IS DISTINCT FROM NEW.party_id THEN
        RAISE EXCEPTION 'allocation %: both items must name the party % %', NEW.id, NEW.party_type, NEW.party_id;
    END IF;
    SELECT organization_id INTO owner FROM accounting.account WHERE id = NEW.control_account_id;
    IF owner <> NEW.organization_id THEN
        RAISE EXCEPTION 'allocation %: the control account belongs to another organization', NEW.id;
    END IF;

    IF NEW.kind = 'UNAPPLY' THEN
        SELECT * INTO origin FROM accounting.allocation WHERE id = NEW.unapply_of_id;
        IF origin.kind IS DISTINCT FROM 'APPLY' OR origin.debit_line_id <> NEW.debit_line_id
            OR origin.credit_line_id <> NEW.credit_line_id OR origin.amount <> NEW.amount THEN
            RAISE EXCEPTION 'allocation %: an unapply must repeat, in full, the APPLY it undoes', NEW.id;
        END IF;
    END IF;

    SELECT COALESCE(SUM(CASE kind WHEN 'APPLY' THEN amount ELSE -amount END), 0) INTO net_d
    FROM accounting.allocation WHERE debit_line_id = d.id;
    SELECT COALESCE(SUM(CASE kind WHEN 'APPLY' THEN amount ELSE -amount END), 0) INTO net_c
    FROM accounting.allocation WHERE credit_line_id = c.id;
    -- (An UNAPPLY repeats an existing APPLY in full and happens at most once, so a net below zero cannot arise.)
    IF net_d > d.debit OR net_c > c.credit THEN
        RAISE EXCEPTION 'allocation %: a line cannot be allocated for more than it carries', NEW.id;
    END IF;
    RETURN NULL;
END
$$;

CREATE CONSTRAINT TRIGGER allocation_sound
    AFTER INSERT ON accounting.allocation
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION accounting.assert_allocation_sound();

-- The allocations in force: every APPLY that has not been undone. What every reader of "paid", "outstanding" and
-- "settled by" starts from - an UNAPPLY row never appears here, and neither does the APPLY it cancelled.
CREATE VIEW accounting.live_allocation AS
SELECT a.id, a.organization_id, a.party_type, a.party_id, a.control_account_id, a.debit_line_id, a.credit_line_id,
       a.amount, a.currency_code, a.allocated_at, a.allocated_by
FROM accounting.allocation a
WHERE a.kind = 'APPLY'
  AND NOT EXISTS (SELECT 1 FROM accounting.allocation u WHERE u.unapply_of_id = a.id);

-- ---------------------------------------------------------------- payment terms
--
-- How an invoice or a bill falls due (core plan 43, X3e): one or more instalments, each a share of the total and a number of
-- days after the document's date - "30 days net" is one line of 100% at 30; "50% now, 50% in 30 days" is two. A term is
-- configuration: its lines never change after it is created (a different schedule is a different term), and a document does
-- not store the term - the dates it chose are on its receivable / payable lines (journal_line.due_on).
--
-- The percents of a term add up to exactly 100 and its days strictly increase; both are checked here, at commit, as well as
-- in the aggregate. Plain uuid for the organization (no foreign key, like every table of this module that names one).

CREATE TABLE accounting.payment_term
(
    id              uuid PRIMARY KEY     DEFAULT uuidv7(),
    organization_id uuid         NOT NULL,
    code            varchar(20)  NOT NULL,
    name            varchar(100) NOT NULL,
    status          varchar(20)  NOT NULL DEFAULT 'ACTIVE',

    created_at      timestamptz  NOT NULL DEFAULT now(),
    created_by      uuid,
    updated_at      timestamptz  NOT NULL DEFAULT now(),
    updated_by      uuid,
    version         bigint       NOT NULL DEFAULT 0,

    CONSTRAINT payment_term_code_unique UNIQUE (organization_id, code),
    CONSTRAINT payment_term_status_valid CHECK (status IN ('ACTIVE', 'ARCHIVED'))
);

CREATE TABLE accounting.payment_term_line
(
    payment_term_id uuid          NOT NULL REFERENCES accounting.payment_term (id),
    line_no         integer       NOT NULL,
    percent         numeric(7, 4) NOT NULL,
    days            integer       NOT NULL,

    PRIMARY KEY (payment_term_id, line_no),
    CONSTRAINT payment_term_line_no_valid CHECK (line_no BETWEEN 0 AND 11),
    CONSTRAINT payment_term_line_percent_valid CHECK (percent > 0 AND percent <= 100),
    CONSTRAINT payment_term_line_days_valid CHECK (days BETWEEN 0 AND 3650)
);

CREATE TRIGGER payment_term_line_immutable BEFORE UPDATE OR DELETE ON accounting.payment_term_line
    FOR EACH ROW EXECUTE FUNCTION platform.forbid_mutation();

CREATE FUNCTION accounting.assert_payment_term_sound() RETURNS trigger
    LANGUAGE plpgsql AS
$$
DECLARE
    total   numeric(9, 4);
    lines   integer;
    ordered boolean;
BEGIN
    SELECT COALESCE(SUM(percent), 0), COUNT(*) INTO total, lines
    FROM accounting.payment_term_line WHERE payment_term_id = NEW.payment_term_id;
    IF total <> 100 THEN
        RAISE EXCEPTION 'payment term %: the percents add up to %, not 100', NEW.payment_term_id, total;
    END IF;
    SELECT COALESCE(bool_and(days > prev_days), true) INTO ordered FROM (
        SELECT days, lag(days) OVER (ORDER BY line_no) AS prev_days
        FROM accounting.payment_term_line WHERE payment_term_id = NEW.payment_term_id) t
    WHERE prev_days IS NOT NULL;
    IF NOT ordered THEN
        RAISE EXCEPTION 'payment term %: the days of its lines must strictly increase', NEW.payment_term_id;
    END IF;
    RETURN NULL;
END
$$;

CREATE CONSTRAINT TRIGGER payment_term_sound
    AFTER INSERT ON accounting.payment_term_line
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION accounting.assert_payment_term_sound();
