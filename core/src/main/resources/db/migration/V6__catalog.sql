-- Product, category, unit of measure, tax code, price. Plan: docs/plans/05-catalog.md
--
-- category, product and price_list are organization-scoped — confirmed with the human directly:
-- each organization has its own catalog, not one shared across the deployment (the spec's original
-- dependency matrix read the other way, and was corrected). uom and tax_code stay global: a
-- kilogram means the same thing everywhere, and NBR sets one VAT rate for everyone regardless of
-- which internal organization is selling.
--
-- No FK from any organization_id here to organization.organization — cross-module reference, plain
-- uuid, no constraint (rule 4, spec §7.1). Existence and active status are a service-level check
-- against organization's published api/query, the same way RoleAssignmentService.owningOrganization
-- already validates a scope.

-- ---------------------------------------------------------------- category
--
-- Flat, one level. No parent/child hierarchy: nothing today asks for one, and a self-referencing
-- tree is exactly the kind of structure the guide says to add when its first file exists, never in
-- advance.

CREATE TABLE catalog.category
(
    id              uuid PRIMARY KEY     DEFAULT uuidv7(),
    organization_id uuid         NOT NULL,
    code            varchar(20)  NOT NULL,
    name            varchar(100) NOT NULL,
    description     varchar(500),
    status          varchar(20)  NOT NULL DEFAULT 'ACTIVE',

    created_at      timestamptz  NOT NULL DEFAULT now(),
    created_by      uuid,
    updated_at      timestamptz  NOT NULL DEFAULT now(),
    updated_by      uuid,
    version         bigint       NOT NULL DEFAULT 0,

    CONSTRAINT category_code_unique UNIQUE (organization_id, code),
    CONSTRAINT category_status_valid CHECK (status IN ('ACTIVE', 'ARCHIVED'))
);

-- No separate organization_id index: category_code_unique (organization_id, code) is a composite
-- unique index whose leading column already serves any query filtering on organization_id alone —
-- a second single-column index on the same leading column would only cost write amplification.

-- ---------------------------------------------------------------- uom
--
-- Global. A kilogram is a kilogram in every organization; a fixed CHECK list would need a
-- migration for every new unit an admin wants, so this is a small master table instead.

CREATE TABLE catalog.uom
(
    id         uuid PRIMARY KEY    DEFAULT uuidv7(),
    code       varchar(20) NOT NULL,
    name       varchar(50) NOT NULL,
    status     varchar(20) NOT NULL DEFAULT 'ACTIVE',

    created_at timestamptz NOT NULL DEFAULT now(),
    created_by uuid,
    updated_at timestamptz NOT NULL DEFAULT now(),
    updated_by uuid,
    version    bigint      NOT NULL DEFAULT 0,

    CONSTRAINT uom_code_unique UNIQUE (code),
    CONSTRAINT uom_status_valid CHECK (status IN ('ACTIVE', 'ARCHIVED'))
);

-- ---------------------------------------------------------------- tax_code
--
-- Global, for the same reason as uom: NBR sets one VAT rate for everyone, regardless of which
-- internal organization is selling.

CREATE TABLE catalog.tax_code
(
    id                uuid PRIMARY KEY     DEFAULT uuidv7(),
    code              varchar(20)  NOT NULL,
    name              varchar(100) NOT NULL,
    rate              numeric(5, 2) NOT NULL,
    -- Whether `rate` is already folded into the price a customer sees, or added on top of it.
    price_inclusive   boolean      NOT NULL DEFAULT false,
    -- Plain uuid, no FK: accounting does not exist yet, and never gets a cross-module FK once it
    -- does (rule 4). Nullable until a chart of accounts exists to point these at.
    input_account_id  uuid,
    output_account_id uuid,
    status            varchar(20)  NOT NULL DEFAULT 'ACTIVE',

    created_at        timestamptz  NOT NULL DEFAULT now(),
    created_by        uuid,
    updated_at        timestamptz  NOT NULL DEFAULT now(),
    updated_by        uuid,
    version           bigint       NOT NULL DEFAULT 0,

    CONSTRAINT tax_code_code_unique UNIQUE (code),
    CONSTRAINT tax_code_rate_sane CHECK (rate >= 0 AND rate <= 100),
    CONSTRAINT tax_code_status_valid CHECK (status IN ('ACTIVE', 'ARCHIVED'))
);

-- ---------------------------------------------------------------- product
--
-- The rich-common-schema-plus-escape-hatch shape: the real catalog spans milk, ghee, cheese,
-- butter, furniture, hand wash — a fixed column set can't hold all of them without either mostly
-- empty columns or perpetual schema growth. Rule applied throughout: if inventory, purchasing or
-- sales will ever filter, sum or index on a field, it is a real column; if it is only ever
-- displayed, it belongs in `attributes`.

CREATE TABLE catalog.product
(
    id                uuid PRIMARY KEY     DEFAULT uuidv7(),
    organization_id   uuid         NOT NULL,
    code              varchar(20)  NOT NULL,
    name              varchar(200) NOT NULL,
    description       varchar(2000),
    category_id       uuid REFERENCES catalog.category (id),
    base_uom_id       uuid         NOT NULL REFERENCES catalog.uom (id),
    tax_code_id       uuid REFERENCES catalog.tax_code (id),

    -- Groups variants of the same conceptual product (Milk 500ml, Milk 1L) for listing/reporting
    -- only — nothing here is inherited. One level deep, checked from both directions in
    -- ProductService (Postgres has no clean declarative way to forbid a self-reference chain of
    -- depth >1) — not every invariant earns a database-level twin, only the ones where a bypass
    -- would be silent and costly. Must belong to the same organization as the row pointing at it;
    -- checked in the service too, the same way RoleAssignmentService checks a role's organization
    -- against its assignment's, because a cross-organization self-reference has no FK to catch it.
    parent_product_id uuid REFERENCES catalog.product (id),

    -- The common shape most distribution goods actually share, whatever kind of product they are.
    -- All nullable: a case of hand wash has no meaningful country_of_origin field to a small
    -- distributor, and nothing here should force a value nobody has.
    brand             varchar(100),
    -- Manufacturer-assigned (EAN/UPC), not this system's own identifier — that is `code`. Unique
    -- per organization, not globally: two organizations legitimately stocking the same
    -- manufactured item would otherwise collide on a real-world barcode that is not theirs to
    -- coordinate.
    barcode           varchar(64),
    manufacturer      varchar(200),
    -- NUMERIC(19,6): Quantity's own scale (rule 8) — a fractional net weight (0.5 kg) must not
    -- round away, and a weight is a quantity, never a floating-point column.
    net_weight        numeric(19, 6),
    pack_size         varchar(50),
    country_of_origin varchar(2),
    -- Below this on-hand quantity, inventory should raise a reorder alert (spec §11.3,
    -- StockBelowReorderLevel) — a Phase 3 consumer; the column exists now because it is
    -- product-level policy, not inventory-level state.
    reorder_point     numeric(19, 6),

    -- Genuinely category-specific, descriptive-only fields — milk's fat content, furniture's
    -- dimensions, hand wash's fragrance. The rule for what belongs here versus a real column
    -- above: if inventory, purchasing or sales will ever filter, sum or index on it, it graduates
    -- to a column; if it is only ever displayed, it stays here. Never validated structurally.
    attributes        jsonb        NOT NULL DEFAULT '{}',

    -- Drives whether inventory requires a batch on every movement of this product (spec §8.4).
    -- Adding the flag now, the table later: this is the one column Phase 2 owes Phase 3.
    is_batch_tracked  boolean      NOT NULL DEFAULT false,
    shelf_life_days   integer,

    status            varchar(20)  NOT NULL DEFAULT 'ACTIVE',

    created_at        timestamptz  NOT NULL DEFAULT now(),
    created_by        uuid,
    updated_at        timestamptz  NOT NULL DEFAULT now(),
    updated_by        uuid,
    version           bigint       NOT NULL DEFAULT 0,

    CONSTRAINT product_code_unique UNIQUE (organization_id, code),
    CONSTRAINT product_status_valid CHECK (status IN ('ACTIVE', 'ARCHIVED')),
    CONSTRAINT product_country_valid CHECK (country_of_origin IS NULL OR country_of_origin ~ '^[A-Z]{2}$'),
    CONSTRAINT product_net_weight_positive CHECK (net_weight IS NULL OR net_weight > 0),
    CONSTRAINT product_reorder_point_not_negative CHECK (reorder_point IS NULL OR reorder_point >= 0),
    -- Aggregate invariant (spec §4.4), backed at the database too: a batch-tracked product must
    -- declare how long it lives, or expiry reporting in Phase 3 has nothing to report against.
    CONSTRAINT product_shelf_life_required_if_tracked
        CHECK (NOT is_batch_tracked OR shelf_life_days IS NOT NULL)
);

-- No separate organization_id index: product_code_unique (organization_id, code) already serves it
-- (same reasoning as category, above).
CREATE INDEX product_category_idx ON catalog.product (category_id) WHERE category_id IS NOT NULL;
CREATE INDEX product_parent_idx ON catalog.product (parent_product_id)
    WHERE parent_product_id IS NOT NULL;
-- Barcode scanning is a lookup, not a scan: the hot path a warehouse app will actually hit.
CREATE UNIQUE INDEX product_barcode_unique
    ON catalog.product (organization_id, barcode) WHERE barcode IS NOT NULL;

COMMENT ON COLUMN catalog.product.is_batch_tracked IS
    'Whether inventory requires a batch on every movement of this product. The batch table itself '
        'arrives with inventory in Phase 3 — this column is what that table will read.';
COMMENT ON COLUMN catalog.product.attributes IS
    'Category-specific, descriptive-only fields — never queried, filtered or summed. A field that '
        'needs any of those graduates to a real column instead. Default empty object, never NULL, '
        'so callers can traverse it without a null check for the common case of "no extras yet".';
COMMENT ON COLUMN catalog.product.parent_product_id IS
    'Groups variants of the same conceptual product for listing only — nothing is inherited from '
        'the parent. One level deep: a product with a parent may not itself be made a parent.';

-- ---------------------------------------------------------------- uom_conversion
--
-- Per product: a case is not the same count for every SKU (12-pack milk vs. 24-pack juice), so the
-- conversion factor belongs to the product, not to the pair of units in the abstract. Implicitly
-- organization-scoped through product_id — no organization_id column of its own, the same way
-- identity.role_permission inherits scope through role_id rather than carrying one.

CREATE TABLE catalog.uom_conversion
(
    id          uuid PRIMARY KEY DEFAULT uuidv7(),
    product_id  uuid    NOT NULL REFERENCES catalog.product (id) ON DELETE CASCADE,
    from_uom_id uuid    NOT NULL REFERENCES catalog.uom (id),
    to_uom_id   uuid    NOT NULL REFERENCES catalog.uom (id),
    -- NUMERIC(19,6): a conversion factor is a quantity ratio, same precision as Quantity itself
    -- (rule 8) — a fractional factor (e.g. 0.5 for "half a case") must not round away.
    factor      numeric(19, 6) NOT NULL,

    CONSTRAINT uom_conversion_unique UNIQUE (product_id, from_uom_id, to_uom_id),
    CONSTRAINT uom_conversion_factor_positive CHECK (factor > 0),
    CONSTRAINT uom_conversion_distinct_units CHECK (from_uom_id <> to_uom_id)
);

-- No separate product_id index: uom_conversion_unique (product_id, from_uom_id, to_uom_id) already
-- serves it (same reasoning as category and product, above).

-- ---------------------------------------------------------------- price_list
--
-- One current price per product per organization. No date-effective tiers, no customer-group,
-- quantity-tier or quality-grade pricing — deliberately deferred, not designed for: the actual
-- mechanism wasn't known, and building one against an unknown requirement is exactly the kind of
-- abstraction the guide says not to create before a second implementation exists. price_list being
-- its own table rather than a column on product is what keeps that door open — adding tiers later
-- is a new table plus a resolution query, not a rework of what ships now.

CREATE TABLE catalog.price_list
(
    id              uuid PRIMARY KEY DEFAULT uuidv7(),
    organization_id uuid    NOT NULL,
    product_id      uuid    NOT NULL REFERENCES catalog.product (id) ON DELETE CASCADE,
    -- NUMERIC(19,4): Money's own scale (rule 8) — never double, never float.
    price           numeric(19, 4) NOT NULL,

    created_at      timestamptz NOT NULL DEFAULT now(),
    created_by      uuid,
    updated_at      timestamptz NOT NULL DEFAULT now(),
    updated_by      uuid,
    version         bigint      NOT NULL DEFAULT 0,

    CONSTRAINT price_list_unique UNIQUE (organization_id, product_id),
    CONSTRAINT price_list_price_not_negative CHECK (price >= 0)
);

-- No separate organization_id index: price_list_unique (organization_id, product_id) already
-- serves it (same reasoning as category, product and uom_conversion, above).
