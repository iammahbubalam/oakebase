# Plan 07 — customer

Status: draft for review · 2026-09-08 · no code written yet · supersedes the customer half of
`docs/plans/06-partner.md`

## Why, and what's already decided

Phase 2's customer half. Sequenced after `supplier` (plan 06) because Phase 5 (`sales`) needs
`customer` later than Phase 4 (`purchasing`) needs `supplier` — see `PROGRESS.md`'s Phase 2
checklist. Same split decision as plan 06, recorded in `PROGRESS.md`'s decision log, 2026-09-08:
`customer` is a stated future CRM (engagement, leads, marketing — not built now, but a real
direction the human has committed to), `supplier` a stated lean vendor master. One `Partner`
aggregate with embedded roles would have coupled the two, forcing whatever the CRM eventually needs
onto the same row a lean vendor master has to stay simple.

**This plan is deliberately the minimal V1 shape, not a CRM.** It exists to be a solid foundation a
CRM gets built *on top of* later — a stable `customer` identity other modules (`sales`, eventually
a CRM module) can reference — not to anticipate what the CRM needs today. Building CRM-shaped
columns now, before there is a second real requirement asking for them, is exactly the
speculative-abstraction mistake `CLAUDE.md` rules out.

**Reused from plan 06-partner.md, same reasoning as plan 06-supplier.md:**

- **Organization-scoped** — `organization_id NOT NULL`, code and BIN unique per organization.
- **Address and contact as their own child entities** with real identity and `@Version`.
- **No roles table, no dual-role machinery** — a customer is just a customer. If the rare party
  that is both customer and supplier ever needs linking, that's a small cross-reference between
  this module and `supplier`, added later, not a reason to merge them now.

**What's different from `supplier`, and why:** `customer` keeps `credit_limit` — a real V1
requirement (spec §4.3, §10.2: sales-order confirmation checks it) — as a direct column on
`customer`, not an embedded role's field. Quoted from the architecture spec, still accurate after
the split: *"A customer's credit limit is Partner [now Customer] policy. A customer's credit
exposure is an Accounting query. The check reads both."* `customer` owns the ceiling; `accounting`
(Phase 3) owns what's actually owed, as journal lines against the AR control account tagged with
`customer_id` — never a stored balance here (rule 1).

## In scope

- `customer` schema: `customer`, `customer_address`, `customer_contact`.
- Full vertical slice: aggregate, repository, service (permission + scope), REST endpoints,
  ETag/`If-Match` on every mutation, request/view records.
- Address and contact as their own child CRUD (create, update, delete), same shape as `supplier`'s.
- Published `api/query`: `CustomerQuery` (existence, active status, organization) and
  `CreditPolicyQuery` (a customer's credit limit — the one method the sales flow in spec §10.2
  actually needs). Both minimal, need-driven — no method added on spec that nothing calls yet.
- `CustomerPermission`: `CUSTOMER_READ`, `CUSTOMER_MANAGE`, checked at
  `ScopeRef.organization(organizationId)`.

## Out of scope

- **Credit exposure** (what a customer currently owes) — an `accounting` query over the general
  ledger once it exists (Phase 3). `customer` never stores a balance (rule 1).
- **Anything CRM-shaped**: leads, pipeline stages, engagement history, marketing consent,
  communication logs, segmentation. All deliberately deferred to a real future CRM module — this
  plan builds the identity that module will reference, not its features.
- **Payment history, statements, aging** — `accounting`/`sales` territory.
- **The dual-role case** — same acceptance as plan 06: two disconnected records, not a shared
  aggregate, per the decision log.
- Multi-currency terms, quotations tied to a customer — deferred project-wide.

## Schema — `V8__customer.sql`

```sql
CREATE SCHEMA IF NOT EXISTS customer;  -- already declared in V1; CREATE TABLE targets it directly

-- Organization-scoped, per the standing default. credit_limit and payment_terms_days are direct
-- columns — no roles table, a customer is never anything else. Deliberately minimal: the
-- foundation a future CRM module gets built on top of, not the CRM itself.
-- Plan: docs/plans/07-customer.md

CREATE TABLE customer.customer
(
    id                 uuid PRIMARY KEY     DEFAULT uuidv7(),
    organization_id    uuid         NOT NULL,
    code               varchar(20)  NOT NULL,
    name               varchar(200) NOT NULL,
    legal_name         varchar(200),
    -- NBR VAT registration — same convention as supplier.bin and the old partner.bin.
    bin                varchar(20),
    -- A ceiling someone chose, not a running total (spec §4.3). NULL means no limit has been set,
    -- not zero. What's actually owed is accounting's job once Phase 3 lands (rule 1).
    credit_limit       numeric(19, 4),
    -- How many days of credit we extend to this customer. Nullable: "terms to be agreed" is a
    -- real state for a brand-new relationship.
    payment_terms_days integer,
    status             varchar(20)  NOT NULL DEFAULT 'ACTIVE',

    created_at         timestamptz  NOT NULL DEFAULT now(),
    created_by         uuid,
    updated_at         timestamptz  NOT NULL DEFAULT now(),
    updated_by         uuid,
    version            bigint       NOT NULL DEFAULT 0,

    CONSTRAINT customer_code_unique UNIQUE (organization_id, code),
    CONSTRAINT customer_status_valid CHECK (status IN ('ACTIVE', 'ARCHIVED')),
    CONSTRAINT customer_credit_limit_not_negative
        CHECK (credit_limit IS NULL OR credit_limit >= 0),
    CONSTRAINT customer_payment_terms_not_negative
        CHECK (payment_terms_days IS NULL OR payment_terms_days >= 0)
);

CREATE UNIQUE INDEX customer_bin_unique
    ON customer.customer (organization_id, bin) WHERE bin IS NOT NULL;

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

    created_at          timestamptz NOT NULL DEFAULT now(),
    created_by          uuid,
    updated_at          timestamptz NOT NULL DEFAULT now(),
    updated_by          uuid,
    version             bigint      NOT NULL DEFAULT 0,

    CONSTRAINT customer_address_type_valid
        CHECK (address_type IN ('BILLING', 'SHIPPING', 'REGISTERED', 'OTHER'))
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
```

No FK from `customer.organization_id` to `organization.organization` — cross-module reference,
plain `uuid`, no constraint (rule 4). Validity checked in the service against `organization`'s
published `api/query`.

## Aggregates and invariants

| Aggregate | Invariants |
|---|---|
| `Customer` | Code unique within its organization; BIN unique within its organization when present; `creditLimit` and `paymentTermsDays`, when present, are not negative. |
| `CustomerAddress` | Belongs to exactly one customer, and that customer must belong to the caller's own organization; `addressType` one of the four declared values. |
| `CustomerContact` | Belongs to exactly one customer; `name` required. |

## API surface

```
GET    /api/v1/customers?organizationId=
POST   /api/v1/customers
GET    /api/v1/customers/{id}
PUT    /api/v1/customers/{id}             (If-Match; name/legalName/bin/creditLimit/paymentTermsDays)
POST   /api/v1/customers/{id}/archive
POST   /api/v1/customers/{id}/activate

GET    /api/v1/customers/{id}/addresses
POST   /api/v1/customers/{id}/addresses
PUT    /api/v1/customers/{id}/addresses/{addressId}   (If-Match, the address's own version)
DELETE /api/v1/customers/{id}/addresses/{addressId}

GET    /api/v1/customers/{id}/contacts
POST   /api/v1/customers/{id}/contacts
PUT    /api/v1/customers/{id}/contacts/{contactId}    (If-Match, the contact's own version)
DELETE /api/v1/customers/{id}/contacts/{contactId}
```

## Error codes

`CustomerError`: `CUSTOMER_NOT_FOUND`, `CUSTOMER_CODE_TAKEN`, `CUSTOMER_ORGANIZATION_INACTIVE`,
`CUSTOMER_BIN_TAKEN`, `CUSTOMER_ADDRESS_NOT_FOUND`, `CUSTOMER_CONTACT_NOT_FOUND`. Needs a new
`CUSTOMER` entry in `ErrorCatalogTest.VALID_PREFIXES`.

## Permissions

`CustomerPermission`: `CUSTOMER_READ`, `CUSTOMER_MANAGE`. Checked at
`ScopeRef.organization(organizationId)`; a customer is loaded then authorized
(`requireReadable`/`requireManageable`), same shape `Category`/`Product`/`Supplier` use.

## Tests, and which of the nine they touch

- **Test 6, sixth module:** a customer created in organization A is invisible (`NOT_FOUND`, not
  `FORBIDDEN`) through organization B's endpoints.
- Every `api/query` method (`CustomerQuery`, `CreditPolicyQuery`) gets a test seeded with raw SQL.
- Aggregate invariants as unit tests: negative `creditLimit`/`paymentTermsDays` refused,
  mutation-tested (deleted, confirmed red, restored).
- Uniqueness: same customer code in two organizations allowed, same code twice in one organization
  refused; same BIN twice in one organization refused, same BIN in two organizations allowed.
- Address/contact CRUD: create, update in place with a correct `If-Match`, refuse a stale one
  (412), delete; an address/contact under another organization's customer is unreachable (404).
- `CreditPolicyQuery.creditLimitOf` returns the stored limit, or empty for an archived/nonexistent
  customer — the exact contract `sales`'s confirmation check (Phase 5) will depend on.

## How the human verifies it by hand

```bash
curl -s -X POST localhost:8080/api/v1/customers \
  -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' \
  -d '{"organizationId":"'$ORG_ID'","code":"GOWALI-RTL-1","name":"Rahim General Store",
       "bin":"001234567-0303","creditLimit":50000.00,"paymentTermsDays":15}'

curl -s -X POST localhost:8080/api/v1/customers/$CUSTOMER_ID/addresses \
  -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' \
  -d '{"addressType":"SHIPPING","addressLine1":"Shop 4, Karwan Bazar","addressCity":"Dhaka",
       "addressCountry":"BD"}'

# same customer id, viewed from a different organization — expect 404 CUSTOMER.NOT_FOUND
curl -s localhost:8080/api/v1/customers/$CUSTOMER_ID -H "Authorization: Bearer $OTHER_ORG_TOKEN"

# negative credit limit — expect 400
curl -s -X POST localhost:8080/api/v1/customers \
  -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' \
  -d '{"organizationId":"'$ORG_ID'","code":"BAD-1","name":"Bad Limit","creditLimit":-100}'
```

## Open questions

None. Scoping and shape decisions already confirmed with the human on plan 06-partner.md and
reaffirmed in the split decision (`PROGRESS.md`, 2026-09-08). `credit_limit` staying on `customer`
rather than moving to a later CRM-specific table is a direct, unforced continuation of spec §4.3 —
nothing about the split changes that reasoning.
