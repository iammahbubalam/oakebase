# Plan 05 — catalog

Status: implemented · 2026-09-03 · see `docs/core/PROGRESS.md`'s "catalog implementation complete" entry

## Why, and what's already decided

Phase 2 of the roadmap (`docs/core/PROGRESS.md`). `catalog` is master data — product, category, UoM,
tax code, price — and per spec §4.1 it's a *supporting* context: the goal is to finish it quickly
and correctly, not to design it forever. `organization` is still the reference implementation for
shape; this plan follows it wherever nothing new is being decided.

**Confirmed with the human before drafting:** the spec's dependency matrix shows `catalog` with no
dependency on `organization`, which read literally means one shared catalog for the whole
deployment. Asked directly — the actual answer is the opposite: **each organization has its own
catalog.** `product`, `category` and `price_list` all get `organization_id`, and are scoped and
authorized exactly the way `identity.role` now is (plan 04): permission **and** scope, checked at
the application service, `NOT_FOUND` for "wrong organization" and "doesn't exist" alike (rule 16).

**One inference I'm making, not asking about, because it's easy to correct in review if wrong:**
`uom` and `tax_code` stay **global**, not per-organization. A kilogram means the same thing
everywhere; NBR sets one VAT rate for everyone regardless of which internal organization is
selling. Both are reference/regulatory data, not a business decision an organization makes for
itself — unlike what it stocks and what it charges, which are genuinely per-organization. If this
is wrong for the real business (different organizations needing different unit definitions or
different tax treatment), say so and it becomes a small schema change, not a big one — neither
table has anything else built on top of it yet.

**Confirmed with the human, second round — the catalog needs to hold genuinely unrelated kinds of
product, not just more milk.** Milk, ghee, furniture and hand wash share almost nothing structurally
(fat content vs. dimensions vs. fragrance), so a fixed column for each would mean most columns
empty for any given product, growing forever as new kinds arrive. The resolution: `product` gets a
solid set of columns for what most distribution goods actually share (brand, barcode, manufacturer,
net weight, pack size, country of origin, reorder point), **plus** an `attributes jsonb` column for
whatever is genuinely category-specific and purely descriptive. The rule for what goes where: if
inventory, purchasing or sales will ever need to filter, sum or index on a field, it is a real
column; if it is only ever displayed, it goes in `attributes`. This is the one place in this schema
where JSONB is deliberate rather than a shortcut — the mega-audit principle stands ("don't use JSON
as a replacement for proper relational modelling when the data has stable business semantics"), and
the fields this covers are exactly the ones whose semantics are *not* stable across product kinds.

**Confirmed, third round: variants (Milk 500ml vs. Milk 1L — conceptually the same product, sold as
different SKUs) get light grouping, not a full parent/variant model.** Each size is still its own
complete `product` row — own price, own barcode, own `attributes`, nothing inherited or merged. The
only addition is a nullable, self-referencing `parent_product_id`, purely so "list every variant of
this product" is a query instead of a naming convention an admin has to follow by hand. Rejected the
heavier option — a base-product "template" that variants inherit fields from — because it needs
read-time inheritance/override resolution and a second concept in the aggregate and the API, for a
benefit ("edit the brand once") that isn't worth that cost yet. One level deep, deliberately: a
product that is itself a variant cannot be made a parent of another product, the same flatness
`category` already commits to and for the same reason — nothing asks for a deeper tree, and a
self-referencing structure with no depth limit is exactly the kind of thing that becomes an
unmanageable mess in an admin UI with no code change required to get there.

**Also confirmed: pricing stays one price per product for V1, deliberately, not as a gap.** Asked
directly whether quantity tiers (buy 10+, pay less) are needed now — the honest answer was "I don't
know yet." Building a tiering engine against an unknown requirement is the over-engineering
`CLAUDE.md` explicitly rules out ("do not create abstractions before a second implementation
exists"). What's built instead is a shape that does not foreclose it: `price_list` is already its
own table, not a column on `product`, so quantity tiers, quality-grade pricing, or category-based
pricing later are each a new table plus a resolution query — not a rework of what ships now. Note
on "price varies by quality": that needs no schema at all — grade-A and grade-B milk are two
different `product` rows with two different `code`s, which this design already supports without
any special handling.

**A correction to the roadmap, not a question:** `docs/core/PROGRESS.md`'s Phase 2 checklist lists
"batch master (product, batch no, manufactured/expiry dates)" under this phase. The spec's own
module-ownership table (§5.1) assigns `batch` to **`inventory`**, not `catalog` — it lives in the
ledger's grain, arrives with `stock_movement` and `stock_balance` in Phase 3, and creating it now
would mean a table with no ledger to reference sitting idle for a phase. What Phase 2 actually
needs, and what spec §8.4 actually says belongs to `product`, is two columns: `is_batch_tracked`
and `shelf_life_days`. The `batch` table itself is out of scope here. `PROGRESS.md`'s checklist
gets corrected to match once this plan is approved.

## In scope

- `catalog.category` — flat, one level. No parent/child hierarchy: nothing today asks for one, and
  a self-referencing tree is exactly the kind of structure the guide says to add "when its first
  file exists, never in advance."
- `catalog.uom` — global reference table, not an enum. A business's actual set of units (each,
  case, kg, litre, dozen, carton...) varies enough between businesses that a fixed `CHECK` list
  would need a migration every time an admin wants a new one; a small master table doesn't.
- `catalog.product` — the aggregate root. Organization-scoped, category and base-UoM references,
  batch-tracking flag, tax code reference, a common set of retail/distribution fields (brand,
  barcode, manufacturer, net weight, pack size, country of origin, reorder point), and an
  `attributes jsonb` column for whatever is genuinely category-specific and display-only.
- `catalog.uom_conversion` — **per product**, not global. A case of one SKU is not the same count
  as a case of another (12-pack milk vs. 24-pack juice), so the conversion factor belongs to the
  product, not to the pair of units in the abstract. Implicitly organization-scoped through
  `product_id` — no `organization_id` column of its own, the same way `identity.role_permission`
  doesn't need one because it inherits scope through `role_id`.
- `catalog.tax_code` — global reference table: code, rate, inclusive/exclusive flag, and **plain,
  unconstrained `uuid` columns** for the input/output account references. `accounting` doesn't
  exist until Phase 3, so there is nothing to foreign-key to yet — and per rule 4, there never will
  be a cross-module FK regardless. The columns exist from day one, nullable, filled in whenever the
  chart of accounts exists to point them at. No later `ALTER TABLE` to add them.
- `catalog.price_list` — organization-scoped, one current price per product. No date-effective
  tiers, no customer-group pricing: nothing asks for either yet, and `price_list` as its own table
  (rather than a column on `product`) is what spec §5.1 already calls for, so extending it later
  costs a column, not a redesign.
- `CatalogPermission` enum, `CatalogError` enum, published `ProductQuery` / `UomConverter` /
  `TaxCodeQuery` / `PriceQuery` in `catalog/api`.
- Full vertical slice for each table: aggregate, repository, service (permission + scope), REST
  endpoints, ETag/`If-Match` on every mutation, request/view records.

## Out of scope

- `catalog.batch` — Phase 3, with `inventory` (see correction above).
- Anything `purchasing`/`sales` need from catalog beyond what's listed — they arrive in their own
  phases and consume `catalog`'s published `api/`, never its tables.
- Quantity-tier, quality-grade or category-based pricing — deliberately deferred, not designed for
  yet (see above). `price_list`'s shape does not block adding any of them later.
- Multi-currency, product images.
- Hierarchical categories.
- Structured validation of `attributes` (a schema-per-category system). It is free-form JSON,
  descriptive only, on purpose — the moment something in it needs to be queried or validated
  structurally, it graduates to a real column, not a JSON-schema layer on top of JSONB.

## Schema — `V6__catalog.sql`

```sql
CREATE SCHEMA IF NOT EXISTS catalog;  -- already declared in V1; CREATE TABLE targets it directly

-- ---------------------------------------------------------------- category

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

CREATE INDEX category_organization_idx ON catalog.category (organization_id);

-- ---------------------------------------------------------------- uom
--
-- Global. A kilogram is a kilogram in every organization; a fixed CHECK list would need a
-- migration for every new unit an admin wants, so this is a small master table instead.

CREATE TABLE catalog.uom
(
    id     uuid PRIMARY KEY    DEFAULT uuidv7(),
    code   varchar(20) NOT NULL,
    name   varchar(50) NOT NULL,
    status varchar(20) NOT NULL DEFAULT 'ACTIVE',

    version bigint     NOT NULL DEFAULT 0,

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

    version           bigint       NOT NULL DEFAULT 0,

    CONSTRAINT tax_code_code_unique UNIQUE (code),
    CONSTRAINT tax_code_rate_sane CHECK (rate >= 0 AND rate <= 100),
    CONSTRAINT tax_code_status_valid CHECK (status IN ('ACTIVE', 'ARCHIVED'))
);

-- ---------------------------------------------------------------- product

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
    -- StockBelowReorderLevel) — a Phase 3 consumer, the column exists now because it is
    -- product-level policy, not inventory-level state.
    reorder_point     numeric(19, 6),

    -- Groups variants of the same conceptual product (Milk 500ml, Milk 1L) for listing/reporting
    -- only — nothing here is inherited. One level deep: enforced in the aggregate, not the
    -- database (Postgres has no clean declarative way to forbid a self-reference chain of depth
    -- >1), the same proportionate choice already made for "base UoM immutable once movements
    -- exist" — not every invariant earns a database-level twin, only the ones where a bypass would
    -- be silent and costly. Must belong to the same organization as the row pointing at it;
    -- checked in the service, the same way RoleAssignmentService checks a role's organization
    -- against its assignment's, because a cross-organization self-reference has no FK to catch it.
    parent_product_id uuid REFERENCES catalog.product (id),

    -- Genuinely category-specific, descriptive-only fields — milk's fat content, furniture's
    -- dimensions, hand wash's fragrance. The rule for what belongs here versus a real column
    -- above: if inventory, purchasing or sales will ever filter, sum or index on it, it graduates
    -- to a column; if it is only ever displayed, it stays here. Never validated structurally —
    -- see "out of scope".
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

CREATE INDEX product_organization_idx ON catalog.product (organization_id);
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

-- ---------------------------------------------------------------- uom_conversion
--
-- Per product: a case is not the same count for every SKU. Implicitly organization-scoped through
-- product_id, the same way role_permission inherits scope through role_id rather than carrying its
-- own organization_id.

CREATE TABLE catalog.uom_conversion
(
    id           uuid PRIMARY KEY DEFAULT uuidv7(),
    product_id   uuid    NOT NULL REFERENCES catalog.product (id) ON DELETE CASCADE,
    from_uom_id  uuid    NOT NULL REFERENCES catalog.uom (id),
    to_uom_id    uuid    NOT NULL REFERENCES catalog.uom (id),
    -- NUMERIC(19,6): a conversion factor is a quantity ratio, same precision as Quantity itself
    -- (rule 8) — a fractional factor (e.g. 0.5 for "half a case") must not round away.
    factor       numeric(19, 6) NOT NULL,

    CONSTRAINT uom_conversion_unique UNIQUE (product_id, from_uom_id, to_uom_id),
    CONSTRAINT uom_conversion_factor_positive CHECK (factor > 0),
    CONSTRAINT uom_conversion_distinct_units CHECK (from_uom_id <> to_uom_id)
);

CREATE INDEX uom_conversion_product_idx ON catalog.uom_conversion (product_id);

-- ---------------------------------------------------------------- price_list
--
-- One current price per product per organization. No date-effective tiers, no customer-group
-- pricing — nothing asks for either yet, and this being its own table rather than a column on
-- product is what makes adding them later a migration, not a redesign.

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

CREATE INDEX price_list_organization_idx ON catalog.price_list (organization_id);
```

No FK from `catalog.product.organization_id` to `organization.organization` — cross-module
reference, plain `uuid`, no constraint (rule 4, spec §7.1). Validity is a service-level check, the
same way `RoleAssignmentService.owningOrganization` already validates a scope against
`organization`'s published `api/query`.

**Correction found while implementing:** the spec's original dependency matrix (§5.2) shows
`catalog` depending on nothing but `shared`/`platform` — written before this plan's organization-
scoping decision existed. Without a dependency on `organization`, nothing could validate an
`organizationId` against a real, active organization before stamping it on a product — `catalog`
would be the one module in the codebase trusting an id on faith. `ModuleBoundaryTest` now allows
`catalog` to depend on `organization`, matching how `identity` already does it — `OrganizationQuery`
only, no table access, no FK. Mechanical, precedented, not re-litigated as a fresh question.

## Aggregates and invariants

| Aggregate | Invariants |
|---|---|
| `Category` | Code unique within its organization. |
| `Uom` | Code globally unique. No behaviour beyond that — it's closer to a value than an aggregate. |
| `TaxCode` | Code globally unique; rate between 0 and 100. |
| `Product` | Code unique within its organization; barcode unique within its organization when present; batch-tracked requires a shelf life (enforced in the aggregate **and** the database — the same belt-and-braces spec §9.3 already uses for the ledger balance invariant); base UoM required; net weight and reorder point, when present, are not negative; a parent product must belong to the same organization and must not itself already have a parent (one level deep). |
| `UomConversion` | Factor positive; the two units must differ; one conversion per (product, from, to) triple. |
| `PriceList` | One row per (organization, product); price not negative. |

`Product`'s "base UoM immutable once movements exist" (spec §4.4) can't be enforced yet — there are
no movements until `inventory` exists in Phase 3. Noted here rather than silently dropped; the
check arrives with the table it depends on.

## API surface

Flat routes, matching `organization`'s existing convention (`/api/v1/branches`, not
`/api/v1/organizations/{id}/branches` for the resource itself — nesting is only for the "list
within a parent" endpoint):

```
GET    /api/v1/categories?organizationId=
POST   /api/v1/categories
GET    /api/v1/categories/{id}
PUT    /api/v1/categories/{id}          (If-Match)
POST   /api/v1/categories/{id}/archive
POST   /api/v1/categories/{id}/activate

GET    /api/v1/uoms                      (global — no organizationId param)
POST   /api/v1/uoms
GET    /api/v1/uoms/{id}
PUT    /api/v1/uoms/{id}                 (If-Match)

GET    /api/v1/tax-codes                 (global)
POST   /api/v1/tax-codes
GET    /api/v1/tax-codes/{id}
PUT    /api/v1/tax-codes/{id}            (If-Match)

GET    /api/v1/products?organizationId=
POST   /api/v1/products
GET    /api/v1/products/{id}
PUT    /api/v1/products/{id}             (If-Match)
POST   /api/v1/products/{id}/archive
POST   /api/v1/products/{id}/activate

GET    /api/v1/products/{id}/variants    (every product with this one as parent_product_id)

GET    /api/v1/products/{id}/conversions
POST   /api/v1/products/{id}/conversions
DELETE /api/v1/products/{id}/conversions/{conversionId}

GET    /api/v1/products/{id}/price?organizationId=
PUT    /api/v1/products/{id}/price       (If-Match; upsert — creating the first price for a
                                           product and updating an existing one are the same
                                           operation, since price_list is one row per product)
```

`uom` and `tax_code` endpoints still take an `organizationId` query parameter on mutations —
**not** because the row is organization-scoped, but because that's what `*_MANAGE` is checked
against (see Permissions below). `GET` takes none; the data is visible to everyone regardless of
organization.

## Error codes

`CatalogError`: `CATEGORY_NOT_FOUND`, `CATEGORY_CODE_TAKEN`, `PRODUCT_NOT_FOUND`,
`PRODUCT_CODE_TAKEN`, `PRODUCT_SHELF_LIFE_REQUIRED`, `UOM_NOT_FOUND`, `UOM_CODE_TAKEN`,
`TAX_CODE_NOT_FOUND`, `TAX_CODE_TAKEN`, `CONVERSION_NOT_FOUND`, `CONVERSION_EXISTS`,
`CONVERSION_SAME_UNIT`, `PRICE_NOT_FOUND`. Same taxonomy shape as `IdentityError`/`OrganizationError`
— `MODULE.CONDITION`, generated into `docs/core/api/error-catalog.md`.

## Permissions

`CatalogPermission`: `CATEGORY_READ`, `CATEGORY_MANAGE`, `PRODUCT_READ`, `PRODUCT_MANAGE`,
`PRICE_READ`, `PRICE_MANAGE`, `UOM_READ`, `UOM_MANAGE`, `TAX_CODE_READ`, `TAX_CODE_MANAGE`. Read and
manage separate for every entity, matching `organization`'s existing split.

`category`/`product`/`price_list` are organization-scoped: checked at
`ScopeRef.organization(organizationId)` exactly like `RoleService` and `BranchService` already do.

**Decided:** `UOM_MANAGE`/`TAX_CODE_MANAGE` are checked at `ScopeRef.organization(callerOrg)` —
the caller's own organization, even though the `uom`/`tax_code` row it touches isn't
organization-scoped. Confirmed with the human: any organization admin holding the permission
should be able to manage global reference data, not only a super admin (who already bypasses this,
and every other check, regardless). Accepted tradeoff: the scope check authorizes the *actor*, not
the *resource* — an org B admin can add a unit that org A then sees too. Acceptable here because a
unit of measure and an NBR-set VAT rate aren't sensitive per-org facts the way a price or a
customer list would be; the operational cost of routing every new unit through one super admin
outweighs the isolation this would otherwise buy.

## Tests, and which of the nine they touch

- **Test 6, again, third module:** a product created in organization A is invisible (`NOT_FOUND`,
  not `FORBIDDEN`) through organization B's endpoints — same shape as `CrossOrganizationIT` and
  `OrganizationBoundRolesIT`.
- Every `api/query` method (`ProductQuery`, `UomConverter`, `TaxCodeQuery`, `PriceQuery`) gets a
  test seeded with raw SQL, per the guide's rule — a fixture built by the code under test can agree
  with a bug in it.
- Aggregate invariants as unit tests: batch-tracked without shelf life refused, by both the
  aggregate and (separately) the raw `CHECK` constraint; conversion factor `<= 0` refused; same
  unit on both sides of a conversion refused.
- Uniqueness: same product code in two organizations allowed; same code twice in one organization
  refused; same barcode twice in one organization refused, the same barcode in two different
  organizations allowed (two organizations legitimately stocking the same manufactured item); global
  `uom`/`tax_code` codes refused on any duplicate regardless of organization.
- `attributes` round-trips arbitrary JSON through create/read without the service inspecting or
  validating its contents — the point being tested is that it is genuinely opaque, not that any
  particular shape is enforced.
- Variants: assigning a parent from a different organization is refused; assigning a parent that
  already has a parent of its own is refused (the one-level-deep rule, deleted and confirmed red
  before restoring — the same mutation discipline every other rule in this codebase gets);
  `GET /products/{id}/variants` returns exactly the products pointing at it, nothing inherited or
  merged from either row.
- `price_list` upsert: first `PUT` creates, second `PUT` on the same product updates the same row
  (not a second one) — asserted by row count, not just by response shape.

## How the human verifies it by hand

```bash
# two very different kinds of product, same schema. organizationId is a body field, not a query
# param, on every mutating endpoint — only the list endpoints (GET ?organizationId=) take it there.
curl -s -X POST 'http://localhost:8080/api/v1/products' \
  -H "Authorization: Bearer $ADMIN_A_TOKEN" -H 'Content-Type: application/json' \
  -d '{"organizationId":"'$ORG_A'","code":"MILK-1L","name":"Milk 1L","baseUomId":"'$EACH_UOM_ID'",
       "brand":"Milk Vita","barcode":"8901030123456","netWeight":1.03,
       "batchTracked":true,"shelfLifeDays":7,
       "attributes":{"fatContentPercent":3.5,"pasteurization":"UHT"}}'

curl -s -X POST 'http://localhost:8080/api/v1/products' \
  -H "Authorization: Bearer $ADMIN_A_TOKEN" -H 'Content-Type: application/json' \
  -d '{"organizationId":"'$ORG_A'","code":"CHAIR-01","name":"Plastic Chair",
       "baseUomId":"'$EACH_UOM_ID'",
       "attributes":{"material":"polypropylene","color":"white","stackable":true}}'

# a second size of the same milk, grouped with the first as a variant
curl -s -X POST 'http://localhost:8080/api/v1/products' \
  -H "Authorization: Bearer $ADMIN_A_TOKEN" -H 'Content-Type: application/json' \
  -d '{"organizationId":"'$ORG_A'","code":"MILK-500ML","name":"Milk 500ml",
       "baseUomId":"'$EACH_UOM_ID'",
       "parentProductId":"'$MILK_1L_ID'","batchTracked":true,"shelfLifeDays":7}'

curl -s "http://localhost:8080/api/v1/products/$MILK_1L_ID/variants" \
  -H "Authorization: Bearer $ADMIN_A_TOKEN"   # -> [ MILK-500ML ]

# same product id, viewed by an org B caller — expect 404 PRODUCT.NOT_FOUND. No organizationId
# param here either: the caller's own scope decides what they can see, not a value they supply.
curl -s "http://localhost:8080/api/v1/products/$PRODUCT_ID" \
  -H "Authorization: Bearer $ADMIN_B_TOKEN"

# batch-tracked with no shelf life — expect 400 PRODUCT.SHELF_LIFE_REQUIRED at the API:
curl -s -X POST 'http://localhost:8080/api/v1/products' \
  -H "Authorization: Bearer $ADMIN_A_TOKEN" -H 'Content-Type: application/json' \
  -d '{"organizationId":"'$ORG_A'","code":"YOGURT-1","name":"Yogurt",
       "baseUomId":"'$EACH_UOM_ID'","batchTracked":true}'

# and separately, that the raw CHECK constraint fires even bypassing the service entirely:
psql -c "INSERT INTO catalog.product (organization_id, code, name, base_uom_id, is_batch_tracked)
         VALUES ('$ORG_A', 'RAW-CHECK-TEST', 'n', '$EACH_UOM_ID', true);"
  # -> ERROR: new row for relation "product" violates check constraint
  #    "product_shelf_life_required_if_tracked"
```

## Open questions

None. Four decisions were made with the human rather than guessed: catalog is per-organization
(not shared deployment-wide), `uom`/`tax_code` management is checked at the caller's own
organization (not super-admin-only), product flexibility is a rich common schema plus an
`attributes` escape hatch rather than a category-attribute engine or a flat schema that can't hold
a furniture item and a carton of milk alike, and variants get light grouping (`parent_product_id`,
one level, nothing inherited) rather than no linking at all or a full template/variant model. All
four are reflected in the schema above.
