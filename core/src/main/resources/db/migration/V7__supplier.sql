-- Supplier: lean vendor master, organization-scoped. Plan: docs/plans/06-supplier.md
--
-- Replaces the abandoned single-Partner-with-roles design (docs/plans/06-partner.md, never
-- implemented, no code or data ever existed against it) — see PROGRESS.md's decision log,
-- 2026-09-08. `partner` is dropped: it never held a single table.

DROP SCHEMA IF EXISTS partner;

CREATE SCHEMA IF NOT EXISTS supplier;

-- Real vendor-master shape for this business's actual supply chain — individual farmers alongside
-- registered companies, mobile banking alongside bank transfer — not a generic textbook field list.
-- See the plan's "Why" section for the reasoning behind every column below.

CREATE TABLE supplier.supplier
(
    id                       uuid PRIMARY KEY     DEFAULT uuidv7(),
    organization_id          uuid         NOT NULL,
    code                     varchar(20)  NOT NULL,
    name                     varchar(200) NOT NULL,
    legal_name               varchar(200),

    -- Individual farmers/collectors are a first-class case for this business's raw-milk supply,
    -- not an edge case — they carry an NID, never a BIN or trade license. Registered companies
    -- carry the reverse. Deliberately not cross-validated against the identity fields below: real
    -- suppliers are messy (a sole proprietor might have both), so this is a classification, not a
    -- constraint on which other fields may be filled in.
    supplier_kind            varchar(20)  NOT NULL DEFAULT 'COMPANY',

    -- Identity documents. All nullable, all independent of supplier_kind above — see the comment
    -- on that column for why nothing here forces a correlation.
    national_id              varchar(30),  -- NID: individual suppliers
    bin                      varchar(20),  -- VAT registration — company suppliers, typically
    tin                      varchar(20),  -- Tax Identification Number: a separate govt id from
                                            -- BIN under Bangladesh's tax regime
    trade_license_no         varchar(50),  -- company suppliers

    -- Free descriptive tag ("Raw Milk", "Packaging", "Equipment", "Services") — not a foreign key.
    -- Upgradeable to a real lookup table later if it ever needs structural querying; nothing asks
    -- for that yet, same restraint catalog's attributes column documents for the same reason.
    category                 varchar(50),

    -- How many days of credit this supplier extends to us. Nullable: "terms to be agreed" is a
    -- real state for a brand-new relationship. Never a balance — accounting's AP ledger owns what
    -- we currently owe (rule 1).
    payment_terms_days       integer,
    -- Supplier-stated expectation from order to delivery — purchasing-planning input for Phase 4,
    -- not a measured/derived figure.
    lead_time_days           integer,
    -- A deliberate, manual judgment call an admin makes — never a score computed from delivery
    -- history (that's a purchasing reporting concern once history exists, not this module's job).
    is_preferred             boolean      NOT NULL DEFAULT false,

    -- Settlement details. Mobile banking (bKash/Nagad/Rocket) is a normal, often primary, channel
    -- for smaller vendors and individual farmers in this market — not a secondary fallback to bank
    -- transfer. One primary method per supplier for now; several per supplier is a real but
    -- unrequested upgrade (a child table, added if that ever becomes a genuine need).
    preferred_payment_method varchar(20),
    bank_name                varchar(200),
    bank_branch              varchar(200),
    bank_account_number      varchar(50),
    bank_routing_number      varchar(20),
    mobile_banking_provider  varchar(20),
    mobile_banking_number    varchar(20),

    website                  varchar(200),
    notes                    text,

    status                   varchar(20)  NOT NULL DEFAULT 'ACTIVE',

    created_at               timestamptz  NOT NULL DEFAULT now(),
    created_by               uuid,
    updated_at               timestamptz  NOT NULL DEFAULT now(),
    updated_by               uuid,
    version                  bigint       NOT NULL DEFAULT 0,

    CONSTRAINT supplier_code_unique UNIQUE (organization_id, code),
    CONSTRAINT supplier_status_valid CHECK (status IN ('ACTIVE', 'ARCHIVED')),
    CONSTRAINT supplier_kind_valid CHECK (supplier_kind IN ('INDIVIDUAL', 'COMPANY')),
    CONSTRAINT supplier_payment_method_valid CHECK (
        preferred_payment_method IS NULL OR
        preferred_payment_method IN ('CASH', 'BANK_TRANSFER', 'MOBILE_BANKING', 'CHEQUE')),
    CONSTRAINT supplier_mobile_provider_valid CHECK (
        mobile_banking_provider IS NULL OR
        mobile_banking_provider IN ('BKASH', 'NAGAD', 'ROCKET', 'OTHER')),
    CONSTRAINT supplier_payment_terms_not_negative
        CHECK (payment_terms_days IS NULL OR payment_terms_days >= 0),
    CONSTRAINT supplier_lead_time_not_negative
        CHECK (lead_time_days IS NULL OR lead_time_days >= 0)
);

CREATE UNIQUE INDEX supplier_bin_unique
    ON supplier.supplier (organization_id, bin) WHERE bin IS NOT NULL;
-- category is a plain filter, not a uniqueness concern — an index earns its place once a real
-- "list suppliers by category" query exists to justify it (Phase 4), not speculatively now.

-- ---------------------------------------------------------------- supplier_address
--
-- Own identity, genuinely edited in place. Columns match shared.Address's default @Embedded
-- prefix exactly (address_line1, address_line2, ...) so the entity embeds it with no override.

CREATE TABLE supplier.supplier_address
(
    id                  uuid PRIMARY KEY DEFAULT uuidv7(),
    supplier_id         uuid        NOT NULL REFERENCES supplier.supplier (id) ON DELETE CASCADE,
    address_type        varchar(20) NOT NULL,
    address_line1       varchar(200),
    address_line2       varchar(200),
    address_city        varchar(100),
    address_district    varchar(100),
    address_postal_code varchar(20),
    address_country     varchar(2),
    is_default          boolean     NOT NULL DEFAULT false,

    created_at          timestamptz NOT NULL DEFAULT now(),
    created_by          uuid,
    updated_at          timestamptz NOT NULL DEFAULT now(),
    updated_by          uuid,
    version             bigint      NOT NULL DEFAULT 0,

    CONSTRAINT supplier_address_type_valid
        CHECK (address_type IN ('BILLING', 'SHIPPING', 'REGISTERED', 'OTHER'))
);

CREATE INDEX supplier_address_supplier_idx ON supplier.supplier_address (supplier_id);

-- ---------------------------------------------------------------- supplier_contact

CREATE TABLE supplier.supplier_contact
(
    id          uuid PRIMARY KEY DEFAULT uuidv7(),
    supplier_id uuid         NOT NULL REFERENCES supplier.supplier (id) ON DELETE CASCADE,
    name        varchar(200) NOT NULL,
    designation varchar(100),
    phone       varchar(50),
    email       varchar(200),
    is_primary  boolean      NOT NULL DEFAULT false,

    created_at  timestamptz  NOT NULL DEFAULT now(),
    created_by  uuid,
    updated_at  timestamptz  NOT NULL DEFAULT now(),
    updated_by  uuid,
    version     bigint       NOT NULL DEFAULT 0
);

CREATE INDEX supplier_contact_supplier_idx ON supplier.supplier_contact (supplier_id);
