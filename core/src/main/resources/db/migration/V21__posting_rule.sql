-- Account determination (core plan 43, X1): which account an automated posting uses, chosen by rules instead of one
-- account per role.
--
-- A rule says: "for this role, in this situation, post to that account". The situation is any combination of a
-- location, an org unit, a product category, a payment method and a reason; the most specific matching rule wins
-- (shared.rule.DecisionTable). No rule matching means today's behaviour exactly: the account mapped to the role in
-- accounting.account. So an organization that adds no rule changes nothing.
--
-- Control roles (receivable, payable, inventory, goods received not invoiced, VAT) take no rules: each keeps its one
-- account, which is what keeps its sub-ledger and the stock ledger equal to the books (plan 43, X0). Keep this CHECK
-- list in lockstep with AccountRole - every role that is not a control role; PostingRuleSchemaIT compares them.
--
-- location_id, org_unit_id and product_category_id are plain uuids with no foreign key (they belong to other modules);
-- the service checks the first two against `organization` when a rule is saved, and a category that does not exist
-- simply never matches. payment_method and reason_code are the upper-case codes of the owning modules' enums.

CREATE TABLE accounting.posting_rule
(
    id                  uuid PRIMARY KEY     DEFAULT uuidv7(),
    organization_id     uuid         NOT NULL,
    role                varchar(40)  NOT NULL,
    location_id         uuid,
    org_unit_id         uuid,
    product_category_id uuid,
    payment_method      varchar(40),
    reason_code         varchar(40),
    account_id          uuid         NOT NULL REFERENCES accounting.account (id),
    status              varchar(20)  NOT NULL DEFAULT 'ACTIVE',

    created_at          timestamptz  NOT NULL DEFAULT now(),
    created_by          uuid,
    updated_at          timestamptz  NOT NULL DEFAULT now(),
    updated_by          uuid,
    version             bigint       NOT NULL DEFAULT 0,

    CONSTRAINT posting_rule_role_valid CHECK (role IN (
        'COGS', 'SALES_REVENUE', 'BANK', 'CASH', 'INVENTORY_GAIN', 'INVENTORY_LOSS',
        'SHARE_CAPITAL', 'SHARE_PREMIUM', 'RETAINED_EARNINGS', 'CURRENT_YEAR_EARNINGS',
        'DRAWINGS', 'SHAREHOLDER_LOAN', 'OPENING_BALANCE_EQUITY',
        'FIXED_ASSETS', 'ACCUM_DEPRECIATION', 'DEPRECIATION_EXPENSE')),
    CONSTRAINT posting_rule_status_valid CHECK (status IN ('ACTIVE', 'ARCHIVED')),
    -- a rule with no condition would be the default, and the default is the account mapped to the role
    CONSTRAINT posting_rule_has_condition CHECK (location_id IS NOT NULL OR org_unit_id IS NOT NULL
        OR product_category_id IS NOT NULL OR payment_method IS NOT NULL OR reason_code IS NOT NULL),
    -- the codes are stored trimmed and upper case (the service normalises them), so that 'cash' and 'CASH' cannot both be
    -- active rules that the matcher would then see as different
    CONSTRAINT posting_rule_codes_normalised CHECK (
        (payment_method IS NULL OR (payment_method <> '' AND payment_method = upper(btrim(payment_method))))
        AND (reason_code IS NULL OR (reason_code <> '' AND reason_code = upper(btrim(reason_code)))))
);

-- Two active rules for one role may not set exactly the same conditions - nothing could say which applies. NULLS NOT
-- DISTINCT so "no location" equals "no location". The same index serves the lookup by (organization, role).
CREATE UNIQUE INDEX posting_rule_active_unique
    ON accounting.posting_rule (organization_id, role, location_id, org_unit_id, product_category_id,
                                payment_method, reason_code) NULLS NOT DISTINCT
    WHERE status = 'ACTIVE';

CREATE INDEX posting_rule_account_idx ON accounting.posting_rule (account_id);
