-- Customer: the foundation a future CRM gets built on top of, not the CRM itself.
-- Organization-scoped. Plan: docs/plans/07-customer.md

CREATE SCHEMA IF NOT EXISTS customer;  -- already declared in V1; CREATE TABLE targets it directly

CREATE TABLE customer.customer
(
    id                 uuid PRIMARY KEY     DEFAULT uuidv7(),
    organization_id    uuid         NOT NULL,
    code               varchar(20)  NOT NULL,
    name               varchar(200) NOT NULL,
    legal_name         varchar(200),
    -- NBR VAT registration — same convention as supplier.bin.
    bin                varchar(20),

    -- Where this party sits in the relationship — independent of `status` below. `status` answers
    -- "is this row usable"; `stage` answers "have they bought from us yet." A dead-end lead and an
    -- accidentally-archived customer are different facts and must not share one column.
    stage              varchar(20)  NOT NULL DEFAULT 'LEAD',
    -- Set once, the first time stage becomes CUSTOMER — preserved even through a later INACTIVE/
    -- reactivate cycle, so "when did this relationship start paying" survives a churn-and-return.
    converted_at       timestamptz,

    -- Where this row came from. ECOMMERCE plus external_reference below is what a future web-store
    -- sync will use to upsert idempotently rather than duplicate on every run.
    source             varchar(20)  NOT NULL DEFAULT 'MANUAL',
    external_reference varchar(100),

    -- Free descriptive segmentation tag ("Retail", "Wholesale", "HORECA", "Institutional") — not a
    -- lookup table, same restraint as supplier.category.
    category           varchar(50),
    -- The number the counter looks a customer up by (plan 16) — stored normalized (digits, optional
    -- leading '+'), one customer per number within an organization.
    phone              varchar(20),
    -- BULK / RETAIL / KHUCHRA — a label for lists and reports; it never decides a price (plan 16).
    price_category     varchar(20),
    -- The identity.user id of whoever owns this relationship. Cross-module, plain uuid, no FK
    -- (rule 4).
    assigned_to        uuid,

    -- A ceiling someone chose, not a running total (spec §4.3). NULL means no limit has been set,
    -- not zero. What's actually owed is accounting's job once Phase 3 lands (rule 1).
    credit_limit       numeric(19, 4),
    payment_terms_days integer,

    notes              text,
    status             varchar(20)  NOT NULL DEFAULT 'ACTIVE',

    created_at         timestamptz  NOT NULL DEFAULT now(),
    created_by         uuid,
    updated_at         timestamptz  NOT NULL DEFAULT now(),
    updated_by         uuid,
    version            bigint       NOT NULL DEFAULT 0,

    CONSTRAINT customer_code_unique UNIQUE (organization_id, code),
    CONSTRAINT customer_status_valid CHECK (status IN ('ACTIVE', 'ARCHIVED')),
    CONSTRAINT customer_stage_valid
        CHECK (stage IN ('LEAD', 'PROSPECT', 'CUSTOMER', 'INACTIVE')),
    CONSTRAINT customer_source_valid CHECK (
        source IN ('MANUAL', 'ECOMMERCE', 'REFERRAL', 'WALK_IN', 'CAMPAIGN', 'OTHER')),
    CONSTRAINT customer_price_category_valid
        CHECK (price_category IS NULL OR price_category IN ('BULK', 'RETAIL', 'KHUCHRA')),
    CONSTRAINT customer_credit_limit_not_negative
        CHECK (credit_limit IS NULL OR credit_limit >= 0),
    CONSTRAINT customer_payment_terms_not_negative
        CHECK (payment_terms_days IS NULL OR payment_terms_days >= 0)
);

CREATE UNIQUE INDEX customer_bin_unique
    ON customer.customer (organization_id, bin) WHERE bin IS NOT NULL;
-- The idempotent-upsert key a future e-commerce sync will use.
CREATE UNIQUE INDEX customer_external_reference_unique
    ON customer.customer (organization_id, external_reference) WHERE external_reference IS NOT NULL;
-- Every pipeline view ("show me my leads") filters by stage within an organization — earns its
-- index now, unlike category, because this is a named, certain query from day one of the API.
CREATE INDEX customer_organization_stage_idx ON customer.customer (organization_id, stage);
-- One live customer per phone number within an organization; also the counter's lookup index. An
-- archived customer releases the number (the human, 2026-09-24): mobile numbers get reused, and a
-- retired customer must not lock a new buyer out of the counter. Un-archiving re-checks it.
CREATE UNIQUE INDEX customer_organization_phone_unique ON customer.customer (organization_id, phone)
    WHERE phone IS NOT NULL AND status <> 'ARCHIVED';

-- ---------------------------------------------------------------- customer_address

CREATE TABLE customer.customer_address
(
    id                  uuid PRIMARY KEY DEFAULT uuidv7(),
    customer_id         uuid        NOT NULL REFERENCES customer.customer (id) ON DELETE CASCADE,
    address_type        varchar(20) NOT NULL,
    address_line1       varchar(200),
    address_line2       varchar(200),
    address_city        varchar(100),
    address_district    varchar(100),
    address_postal_code varchar(20),
    address_country     varchar(2),
    is_default          boolean     NOT NULL DEFAULT false,

    -- The place on the map (core plan 31): where a delivery goes, taken by typing, from the phone's location,
    -- from a map or from a pasted link. All or nothing; the database refuses half a point, an impossible one
    -- and the classic (0, 0) mistake whatever code writes the row. numeric(9,6) is about a tenth of a metre.
    latitude            numeric(9, 6),
    longitude           numeric(9, 6),
    point_source        varchar(10),
    point_accuracy_m    numeric(8, 1),
    point_set_at        timestamptz,
    point_set_by        uuid,

    created_at          timestamptz NOT NULL DEFAULT now(),
    created_by          uuid,
    updated_at          timestamptz NOT NULL DEFAULT now(),
    updated_by          uuid,
    version             bigint      NOT NULL DEFAULT 0,

    CONSTRAINT customer_address_type_valid
        CHECK (address_type IN ('BILLING', 'SHIPPING', 'REGISTERED', 'OTHER')),
    CONSTRAINT customer_address_latitude_range
        CHECK (latitude IS NULL OR latitude BETWEEN -90 AND 90),
    CONSTRAINT customer_address_longitude_range
        CHECK (longitude IS NULL OR longitude BETWEEN -180 AND 180),
    CONSTRAINT customer_address_point_whole
        CHECK ((latitude IS NULL) = (longitude IS NULL)
           AND (latitude IS NULL) = (point_source IS NULL)
           AND (latitude IS NULL) = (point_set_at IS NULL)),
    CONSTRAINT customer_address_point_source_valid
        CHECK (point_source IS NULL OR point_source IN ('MANUAL', 'DEVICE', 'MAP', 'LINK')),
    CONSTRAINT customer_address_point_not_null_island
        CHECK (latitude IS NULL OR NOT (latitude = 0 AND longitude = 0)),
    CONSTRAINT customer_address_point_accuracy
        CHECK (point_accuracy_m IS NULL OR point_accuracy_m BETWEEN 0 AND 100000)
);

CREATE INDEX customer_address_customer_idx ON customer.customer_address (customer_id);

-- ---------------------------------------------------------------- customer_contact

CREATE TABLE customer.customer_contact
(
    id          uuid PRIMARY KEY DEFAULT uuidv7(),
    customer_id uuid         NOT NULL REFERENCES customer.customer (id) ON DELETE CASCADE,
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

CREATE INDEX customer_contact_customer_idx ON customer.customer_contact (customer_id);

-- ---------------------------------------------------------------- customer_interaction
--
-- The relationship's history — a visit, a call, an email, a meeting. Own identity, genuinely
-- edited in place, same shape as address/contact rather than a new append-only ledger — this is a
-- CRM activity note, not one of the five ledgers rule 3 names.

CREATE TABLE customer.customer_interaction
(
    id               uuid PRIMARY KEY DEFAULT uuidv7(),
    customer_id      uuid        NOT NULL REFERENCES customer.customer (id) ON DELETE CASCADE,
    interaction_type varchar(20) NOT NULL,
    -- When the visit/call/meeting actually happened — distinct from created_at, because an
    -- interaction is often logged after the fact (rule 9).
    occurred_at      timestamptz NOT NULL,
    notes            text,

    created_at       timestamptz NOT NULL DEFAULT now(),
    created_by       uuid,
    updated_at       timestamptz NOT NULL DEFAULT now(),
    updated_by       uuid,
    version          bigint      NOT NULL DEFAULT 0,

    CONSTRAINT customer_interaction_type_valid
        CHECK (interaction_type IN ('VISIT', 'CALL', 'EMAIL', 'MEETING', 'OTHER'))
);

CREATE INDEX customer_interaction_customer_idx
    ON customer.customer_interaction (customer_id, occurred_at DESC);
