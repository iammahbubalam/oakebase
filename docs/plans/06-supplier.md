# Plan 06 — supplier

Status: draft for review · 2026-09-08 · no code written yet · supersedes `docs/plans/06-partner.md`

## Why, and what's already decided

Phase 2's supplier half (`docs/PROGRESS.md`). Replaces the single `partner` module planned earlier
this phase — see `PROGRESS.md`'s decision log, 2026-09-08, for the full reasoning. Short version:
`customer` is a stated future CRM, `supplier` is a stated lean vendor master. Forcing both onto one
`Partner` aggregate with an embedded-roles collection bought exactly one thing — a shared identity
for the rare party that is genuinely both — at the cost of coupling two things that will grow at
different rates and are used differently from day one. Confirmed directly with the human that the
dual-role case is rare enough in general, not just for this business, to accept as two disconnected
records rather than design around.

`supplier` is the one Phase 4 (`purchasing`) actually needs first, so it goes first even though
plan 06-partner.md's numbering already used "06" — this plan takes that slot; `customer` is 07.

**Everything below reuses what plan 06-partner.md already worked out and confirmed with the
human**, minus the parts that only existed to support the dual-role case:

- **Organization-scoped**, confirmed with the human — the default for every module going forward
  (`organization_id NOT NULL`, code and BIN unique per organization, not globally).
- **Address and contact as their own child entities** with real identity and `@Version` — a
  supplier can have two shipping addresses, an admin edits or deletes one specific one by its own
  id. Same shape `partner_address`/`partner_contact` already had.
- **No credit limit.** `credit_limit` on the old `partner_role` row meant "how much we let this
  party owe us" — meaningless for a supplier, since the business owes *them*, not the reverse. A
  supplier does have payment terms (net 30, net 60), which stays as `payment_terms_days` — a term
  the supplier extends to us, not a balance either side owns (rule 1 still applies: nothing here is
  a running total, `accounting`'s AP ledger owns that once Phase 3 lands).

**What's gone, because it only existed for the dual-role case:** no `partner_role` table, no
embedded role collection, no "must hold ≥1 role" invariant, no role add/update/remove endpoints. A
supplier is just a supplier — `payment_terms_days` is a direct column on `supplier`, the way
`credit_limit` will be a direct column on `customer` (plan 07).

## In scope

- `supplier` schema: `supplier`, `supplier_address`, `supplier_contact`.
- Full vertical slice: aggregate, repository, service (permission + scope), REST endpoints,
  ETag/`If-Match` on every mutation, request/view records.
- Address and contact as their own child CRUD (create, update, delete — no archive/activate; a
  wrong address is deleted, not archived, matching `uom_conversion`'s precedent for genuinely
  disposable child rows... except addresses/contacts here are genuinely edited in place, so they
  keep their own `@Version`, matching `price_list`'s precedent instead — same reasoning
  06-partner.md already worked out for `partner_address`/`partner_contact`).
- Published `api/query`: `SupplierQuery` — existence, active status, organization — the minimal
  surface `purchasing` will actually call in Phase 4. No method added speculatively.
- `SupplierPermission`: `SUPPLIER_READ`, `SUPPLIER_MANAGE`, checked at
  `ScopeRef.organization(organizationId)`, same shape as `category`/`product`.

## Out of scope

- **Any balance or exposure** — what the business currently owes a supplier is an `accounting`
  query over the AP ledger (Phase 3/4), never a stored field here (rule 1).
- **CRM-shaped features** — none apply to supplier by design; this module stays lean on purpose.
- **The dual-role case** (a party that is both customer and supplier) — accepted as two
  disconnected records per the decision log. If it ever becomes a real, recurring need, the fix is
  a small cross-reference between the two modules, not a redesign back into one aggregate.
- Multi-currency terms, landed-cost-specific vendor fields — deferred project-wide.
- A generic "party type" or shared base table for `supplier`/`customer` — the two modules share a
  lot of shape (this plan and plan 07 look similar on purpose) but nothing calls for a shared table
  or shared aggregate; duplicated shape across two small modules is cheaper than a shared
  abstraction with two callers pulling it in different directions as they diverge.

## Schema — `V7__supplier.sql`

```sql
CREATE SCHEMA IF NOT EXISTS supplier;  -- already declared in V1; CREATE TABLE targets it directly

-- Organization-scoped, per the standing default confirmed with the human. Lean on purpose: no
-- credit_limit (meaningless here — see the plan's "Why"), no roles table (supplier is never
-- anything else). Plan: docs/plans/06-supplier.md

CREATE TABLE supplier.supplier
(
    id                 uuid PRIMARY KEY     DEFAULT uuidv7(),
    organization_id    uuid         NOT NULL,
    code               varchar(20)  NOT NULL,
    name               varchar(200) NOT NULL,
    legal_name         varchar(200),
    -- NBR VAT registration — same convention as organization.organization.bin and the old
    -- partner.bin. Unique per organization when present, not globally.
    bin                varchar(20),
    -- How many days of credit this supplier extends to us. Nullable: "terms to be agreed" is a
    -- real state for a brand-new relationship. Never a balance — accounting's AP ledger owns what
    -- we currently owe.
    payment_terms_days integer,
    status             varchar(20)  NOT NULL DEFAULT 'ACTIVE',

    created_at         timestamptz  NOT NULL DEFAULT now(),
    created_by         uuid,
    updated_at         timestamptz  NOT NULL DEFAULT now(),
    updated_by         uuid,
    version            bigint       NOT NULL DEFAULT 0,

    CONSTRAINT supplier_code_unique UNIQUE (organization_id, code),
    CONSTRAINT supplier_status_valid CHECK (status IN ('ACTIVE', 'ARCHIVED')),
    CONSTRAINT supplier_payment_terms_not_negative
        CHECK (payment_terms_days IS NULL OR payment_terms_days >= 0)
);

CREATE UNIQUE INDEX supplier_bin_unique
    ON supplier.supplier (organization_id, bin) WHERE bin IS NOT NULL;

-- ---------------------------------------------------------------- supplier_address
--
-- Own identity, genuinely edited in place — same shape partner_address had.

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
```

No FK from `supplier.organization_id` to `organization.organization` — cross-module reference,
plain `uuid`, no constraint (rule 4). Validity checked in the service against `organization`'s
published `api/query`, same as `catalog.product` already does.

## Aggregates and invariants

| Aggregate | Invariants |
|---|---|
| `Supplier` | Code unique within its organization; BIN unique within its organization when present; `paymentTermsDays`, when present, is not negative. |
| `SupplierAddress` | Belongs to exactly one supplier, and that supplier must belong to the caller's own organization — checked in the service, same shape as `PartnerService` would have; `addressType` one of the four declared values. |
| `SupplierContact` | Belongs to exactly one supplier; `name` required. |

## API surface

```
GET    /api/v1/suppliers?organizationId=
POST   /api/v1/suppliers
GET    /api/v1/suppliers/{id}
PUT    /api/v1/suppliers/{id}             (If-Match; name/legalName/bin/paymentTermsDays)
POST   /api/v1/suppliers/{id}/archive
POST   /api/v1/suppliers/{id}/activate

GET    /api/v1/suppliers/{id}/addresses
POST   /api/v1/suppliers/{id}/addresses
PUT    /api/v1/suppliers/{id}/addresses/{addressId}   (If-Match, the address's own version)
DELETE /api/v1/suppliers/{id}/addresses/{addressId}

GET    /api/v1/suppliers/{id}/contacts
POST   /api/v1/suppliers/{id}/contacts
PUT    /api/v1/suppliers/{id}/contacts/{contactId}    (If-Match, the contact's own version)
DELETE /api/v1/suppliers/{id}/contacts/{contactId}
```

## Error codes

`SupplierError`: `SUPPLIER_NOT_FOUND`, `SUPPLIER_CODE_TAKEN`, `SUPPLIER_ORGANIZATION_INACTIVE`,
`SUPPLIER_BIN_TAKEN`, `SUPPLIER_ADDRESS_NOT_FOUND`, `SUPPLIER_CONTACT_NOT_FOUND`. Needs a new
`SUPPLIER` entry in `ErrorCatalogTest.VALID_PREFIXES` — `PARTNER` is there today from the abandoned
plan and gets removed in the same change, since nothing will ever use it now.

## Permissions

`SupplierPermission`: `SUPPLIER_READ`, `SUPPLIER_MANAGE`. One split, not more — managing a
supplier's addresses and contacts falls under `SUPPLIER_MANAGE`, same as `catalog`'s
`PRODUCT_MANAGE` covering a product's UoM conversions. Checked at
`ScopeRef.organization(organizationId)`; a supplier is loaded then authorized
(`requireReadable`/`requireManageable`), same shape `Category`/`Product` use, since there is no
`SUPPLIER` `ScopeType`.

## Tests, and which of the nine they touch

- **Test 6, fifth module:** a supplier created in organization A is invisible (`NOT_FOUND`, not
  `FORBIDDEN`) through organization B's endpoints.
- Every `api/query` method (`SupplierQuery`) gets a test seeded with raw SQL.
- Aggregate invariants as unit tests: negative `paymentTermsDays` refused, mutation-tested (deleted,
  confirmed red, restored).
- Uniqueness: same supplier code in two organizations allowed, same code twice in one organization
  refused; same BIN twice in one organization refused, same BIN in two organizations allowed.
- Address/contact CRUD: create, update in place with a correct `If-Match`, refuse a stale one
  (412), delete; an address/contact under another organization's supplier is unreachable (404).

## How the human verifies it by hand

```bash
curl -s -X POST localhost:8080/api/v1/suppliers \
  -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' \
  -d '{"organizationId":"'$ORG_ID'","code":"AGRO-1","name":"Agro Traders",
       "bin":"001234567-0202","paymentTermsDays":30}'

curl -s -X POST localhost:8080/api/v1/suppliers/$SUPPLIER_ID/addresses \
  -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' \
  -d '{"addressType":"REGISTERED","addressLine1":"House 12, Road 5","addressCity":"Dhaka",
       "addressCountry":"BD"}'

# same supplier id, viewed from a different organization — expect 404 SUPPLIER.NOT_FOUND
curl -s localhost:8080/api/v1/suppliers/$SUPPLIER_ID -H "Authorization: Bearer $OTHER_ORG_TOKEN"

# negative payment terms — expect 400
curl -s -X POST localhost:8080/api/v1/suppliers \
  -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' \
  -d '{"organizationId":"'$ORG_ID'","code":"BAD-1","name":"Bad Terms","paymentTermsDays":-5}'
```

## Open questions

None. Scoping and shape reuse decisions already confirmed with the human on plan 06-partner.md and
reaffirmed in the split decision (`PROGRESS.md`, 2026-09-08).
