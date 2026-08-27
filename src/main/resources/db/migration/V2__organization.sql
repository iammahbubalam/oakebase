-- Organization → Branch → Warehouse.
--
-- The structural spine every other module scopes to. Plan: docs/plans/01-organization.md
--
-- Foreign keys are used freely here because all three tables belong to the same module.
-- Cross-module references elsewhere are plain uuid columns with no constraint (spec §7.1).
--
-- `code` on all three tables is a business key: set once, never updated. It appears inside
-- document numbers (SO-DHK-2026-000042), so changing it would orphan every historical document
-- that quotes it. Enforced in the aggregate, not by the database — Postgres has no "immutable
-- column" constraint short of a trigger, and one trigger per column is not worth the noise.

-- ---------------------------------------------------------------- organization

CREATE TABLE organization.organization
(
    id                      uuid PRIMARY KEY     DEFAULT uuidv7(),
    code                    varchar(20)  NOT NULL,
    name                    varchar(200) NOT NULL,
    legal_name              varchar(200),
    bin                     varchar(20),
    base_currency           varchar(3)   NOT NULL DEFAULT 'BDT',
    fiscal_year_start_month smallint     NOT NULL DEFAULT 7,
    timezone                varchar(50)  NOT NULL DEFAULT 'Asia/Dhaka',
    status                  varchar(20)  NOT NULL DEFAULT 'ACTIVE',

    created_at              timestamptz  NOT NULL DEFAULT now(),
    created_by              uuid,
    updated_at              timestamptz  NOT NULL DEFAULT now(),
    updated_by              uuid,
    version                 bigint       NOT NULL DEFAULT 0,

    CONSTRAINT organization_code_unique UNIQUE (code),
    CONSTRAINT organization_status_valid CHECK (status IN ('ACTIVE', 'ARCHIVED')),
    CONSTRAINT organization_fiscal_month_valid CHECK (fiscal_year_start_month BETWEEN 1 AND 12),
    CONSTRAINT organization_currency_valid CHECK (base_currency ~ '^[A-Z]{3}$')
);

COMMENT ON COLUMN organization.organization.bin IS
    'Business Identification Number — NBR VAT registration.';
COMMENT ON COLUMN organization.organization.fiscal_year_start_month IS
    'Month the fiscal year opens. 7 = July, the Bangladesh convention. Accounting reads this.';
COMMENT ON COLUMN organization.organization.timezone IS
    'IANA zone. Everything is stored UTC, but a daily close needs to know when the day ended: '
        'without this, day boundaries and fiscal period edges silently run six hours early.';

-- ---------------------------------------------------------------- branch

CREATE TABLE organization.branch
(
    id                  uuid PRIMARY KEY     DEFAULT uuidv7(),
    organization_id     uuid         NOT NULL,
    code                varchar(20)  NOT NULL,
    name                varchar(200) NOT NULL,

    address_line1       varchar(200),
    address_line2       varchar(200),
    address_city        varchar(100),
    address_district    varchar(100),
    address_postal_code varchar(20),
    address_country     varchar(2),

    phone               varchar(50),
    email               varchar(200),
    status              varchar(20)  NOT NULL DEFAULT 'ACTIVE',

    created_at          timestamptz  NOT NULL DEFAULT now(),
    created_by          uuid,
    updated_at          timestamptz  NOT NULL DEFAULT now(),
    updated_by          uuid,
    version             bigint       NOT NULL DEFAULT 0,

    CONSTRAINT branch_organization_fk FOREIGN KEY (organization_id)
        REFERENCES organization.organization (id),
    CONSTRAINT branch_code_unique UNIQUE (organization_id, code),
    CONSTRAINT branch_status_valid CHECK (status IN ('ACTIVE', 'ARCHIVED')),
    CONSTRAINT branch_country_valid CHECK (address_country IS NULL OR address_country ~ '^[A-Z]{2}$')
);

CREATE INDEX branch_organization_status_idx
    ON organization.branch (organization_id, status);

-- Codes are unique per organization, not globally: two companies may both have a 'DHK' branch.
--
-- Fixed-width `char(n)` is deliberately avoided everywhere: Postgres stores it as bpchar and
-- space-pads to the declared width, so 'BD' compares unequal to 'BD ' in some contexts and
-- Hibernate reports a type mismatch against a String field. varchar + CHECK gives the same
-- guarantee without the padding.

-- ---------------------------------------------------------------- warehouse

-- A warehouse belongs to an organization, not to a branch. Branch and warehouse are siblings:
-- a central distribution centre supplies several branches and is nobody's branch warehouse, while
-- a branch may keep a small store of its own, and stock moves between all of them by transfer.
--
-- Deliberately not a nullable branch_id: NULL would be ambiguous between "central by design" and
-- "nobody filled it in", needing a discriminator column and a paired CHECK to disambiguate. None
-- of that is required once the relationship is simply absent.
--
-- Consequence for authorization: scope does not cascade branch -> warehouse, because there is no
-- path to cascade along. Reaching a warehouse takes an explicit warehouse grant or organization
-- scope. Stricter, and it falls out of the model rather than needing a rule.

CREATE TABLE organization.warehouse
(
    id                   uuid PRIMARY KEY     DEFAULT uuidv7(),
    organization_id      uuid         NOT NULL,
    code                 varchar(20)  NOT NULL,
    name                 varchar(200) NOT NULL,
    type                 varchar(20)  NOT NULL DEFAULT 'MAIN',
    allow_negative_stock boolean      NOT NULL DEFAULT false,
    status               varchar(20)  NOT NULL DEFAULT 'ACTIVE',

    created_at           timestamptz  NOT NULL DEFAULT now(),
    created_by           uuid,
    updated_at           timestamptz  NOT NULL DEFAULT now(),
    updated_by           uuid,
    version              bigint       NOT NULL DEFAULT 0,

    CONSTRAINT warehouse_organization_fk FOREIGN KEY (organization_id)
        REFERENCES organization.organization (id),
    -- Unique per company, not per branch: a warehouse code is quoted by humans and printed on
    -- transfer documents. Matches how branch already keys.
    CONSTRAINT warehouse_code_unique UNIQUE (organization_id, code),
    CONSTRAINT warehouse_status_valid CHECK (status IN ('ACTIVE', 'ARCHIVED')),
    CONSTRAINT warehouse_type_valid CHECK (type IN ('MAIN', 'RETAIL', 'TRANSIT', 'QUARANTINE'))
);

CREATE INDEX warehouse_organization_status_idx
    ON organization.warehouse (organization_id, status);

COMMENT ON COLUMN organization.warehouse.type IS
    'MAIN general storage · RETAIL shop floor · TRANSIT holds goods in flight between warehouses '
        'so transfers can model real transit time without changing the stock ledger · '
        'QUARANTINE received but not yet accepted.';
COMMENT ON COLUMN organization.warehouse.allow_negative_stock IS
    'Per-warehouse override. Default deny: an issue that would drive on-hand below zero is '
        'rejected by the Inventory aggregate.';
