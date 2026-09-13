# Plan 06 — supplier

Status: draft for review · 2026-09-08 · no code written yet · supersedes `docs/core/plans/06-partner.md`

## Why, and what's already decided

Phase 2's supplier half (`docs/core/PROGRESS.md`). Replaces the single `partner` module planned earlier
this phase — see `PROGRESS.md`'s decision log, 2026-09-08, for the full reasoning. Short version:
`customer` is a stated future CRM, `supplier` is a stated lean vendor master. Forcing both onto one
`Partner` aggregate with an embedded-roles collection bought exactly one thing — a shared identity
for the rare party that is genuinely both — at the cost of coupling two things that will grow at
different rates and are used differently from day one. Confirmed directly with the human that the
dual-role case is rare enough in general, not just for this business, to accept as two disconnected
records rather than design around.

`supplier` is the one Phase 4 (`purchasing`) actually needs first, so it goes first even though
plan 06-partner.md's numbering already used "06" — this plan takes that slot; `customer` is 07.

**Reused from plan 06-partner.md, confirmed with the human already:**

- **Organization-scoped**, the default for every module going forward.
- **Address and contact as their own child entities** with real identity and `@Version`.
- **No `partner_role` table, no dual-role machinery.** A supplier is just a supplier —
  `payment_terms_days` and everything else below are direct columns.
- **No credit limit.** `credit_limit` means "how much we let this party owe us" — meaningless for a
  supplier, since the business owes *them*, never the reverse.

**Second round, confirmed with the human: this module needed to be substantially more real than a
name-and-address record.** Asked directly what a realistic vendor master looks like for this actual
business, not a generic textbook one. The answer shapes every addition below — each earns its place
by being something this specific supply chain actually needs, not "every field a big ERP has."

- **Individual suppliers are a first-class case, not an edge case.** Acme Dairy's raw milk does not
  only come from registered companies — a meaningful share comes from individual farmers who have
  no BIN, no trade license, and are identified by NID instead. Treating "supplier" as always meaning
  "a registered company" would make the module wrong for exactly the supply-chain link this
  business's dairy lineage cares most about. `supplier_kind` (`INDIVIDUAL` / `COMPANY`) makes that
  distinction explicit rather than leaving every registration-shaped field to be silently ignored
  for half of all real rows.
- **How suppliers actually get paid, in Bangladesh, is not always a bank transfer.** Mobile banking
  (bKash, Nagad, Rocket) is a normal, often primary, settlement channel for smaller vendors and
  individual farmers — closer to the common case than the exception for this business's supplier
  base. `preferred_payment_method` plus the bank *and* mobile-banking detail fields mean
  `purchasing`'s future payment step (Phase 4) has somewhere real to read from, instead of assuming
  every supplier gets paid the same way a large company would.
- **Lead time and a manual preferred flag are supplier-stated policy, not a derived number** — the
  same category as `credit_limit` on `customer`: a ceiling or expectation someone recorded, never a
  balance or a computed score (rule 1 stays intact). `lead_time_days` is what the supplier tells you
  to expect from order to delivery; `is_preferred` is a deliberate manual judgment call an admin
  makes, not a rating computed from delivery history — that computation is a `purchasing` reporting
  concern for later, once there is delivery history to compute it from, not something this module
  should pretend to derive today.
- **`category` is a free descriptive tag** (`"Raw Milk"`, `"Packaging"`, `"Equipment"`,
  `"Services"`), not a foreign key into a lookup table. A dedicated category master table is the
  kind of machinery `catalog.category` earns because products get filtered, reported and organized
  by it constantly; nothing here yet asks for that weight on suppliers, so a plain column is the
  proportionate choice — upgradeable to a real table later if it ever needs to be queried
  structurally, the same reasoning `catalog`'s `attributes` JSONB column already uses for "display
  vs. queryable."

**Deliberately still excluded, so this doesn't tip into building an ERP module nobody asked for:**
multiple bank accounts per supplier (one primary settlement method is what's needed now — a child
table for several is a real but unrequested upgrade); bank-detail verification/KYC workflow;
document/attachment storage (trade license scans, NID copies); a computed supplier scorecard or
performance rating (that's a `purchasing` analytics feature, needs delivery history that doesn't
exist until Phase 4); the supplier self-service portal the human asked about separately — tracked
in `docs/core/BACKLOG.md` instead, since it depends on `purchasing` and `accounting` data that doesn't
exist yet and needs its own, much simpler authentication design (an ownership check, not
`identity`'s staff RBAC — see the backlog entry for the reasoning).

## In scope

- `supplier` schema: `supplier`, `supplier_address`, `supplier_contact`.
- Full vertical slice: aggregate, repository, service (permission + scope), REST endpoints,
  ETag/`If-Match` on every mutation, request/view records.
- Address and contact as their own child CRUD (create, update, delete) — genuinely edited in place,
  so they keep their own `@Version`, matching `price_list`'s precedent.
- Published `api/query`: `SupplierQuery` — existence, active status, organization, and the fields
  `purchasing` will actually read (`preferredPaymentMethod`, bank/mobile-banking details, when it
  builds the payment step in Phase 4). No method added speculatively beyond that.
- `SupplierPermission`: `SUPPLIER_READ`, `SUPPLIER_MANAGE`, checked at
  `ScopeRef.organization(organizationId)`, same shape as `category`/`product`.

## Out of scope

- **Any balance or exposure** — what the business currently owes a supplier is an `accounting`
  query over the AP ledger (Phase 3/4), never a stored field here (rule 1).
- **Computed supplier performance/rating** — a `purchasing` reporting concern once delivery history
  exists; `is_preferred` here is a manual, human judgment flag, not a derived score.
- **Multiple bank accounts, KYC/verification workflow, document attachments** — real features, not
  requested yet; the schema below doesn't block adding any of them later.
- **The supplier self-service portal** — tracked in `docs/core/BACKLOG.md`; depends on `purchasing` and
  `accounting`, and needs its own authentication design, not `identity`'s staff RBAC.
- **The dual-role case** (a party that is both customer and supplier) — accepted as two
  disconnected records per the decision log.
- Multi-currency terms, landed-cost-specific vendor fields — deferred project-wide.
- A generic "party type" or shared base table for `supplier`/`customer` — the two modules share
  some shape on purpose, but nothing calls for a shared table or aggregate.

## Schema — `V7__supplier.sql`

```sql
CREATE SCHEMA IF NOT EXISTS supplier;  -- already declared in V1; CREATE TABLE targets it directly

-- Organization-scoped, per the standing default confirmed with the human. Real vendor-master
-- shape for this business's actual supply chain — individual farmers alongside registered
-- companies, mobile banking alongside bank transfer — not a generic textbook field list.
-- Plan: docs/core/plans/06-supplier.md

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
    -- we currently owe.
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
| `Supplier` | Code unique within its organization; BIN unique within its organization when present; `supplierKind` one of `INDIVIDUAL`/`COMPANY`; `preferredPaymentMethod`, when present, one of the four declared values; `mobileBankingProvider`, when present, one of the four declared values; `paymentTermsDays`/`leadTimeDays`, when present, are not negative. |
| `SupplierAddress` | Belongs to exactly one supplier, and that supplier must belong to the caller's own organization; `addressType` one of the four declared values. |
| `SupplierContact` | Belongs to exactly one supplier; `name` required. |

Deliberately **not** enforced: any correlation between `supplierKind` and which identity fields are
filled in (an individual with a BIN, a company with an NID) — real suppliers are messier than a
clean rule would allow for, so this stays a classification tag, not a constraint.

## API surface

```
GET    /api/v1/suppliers?organizationId=
POST   /api/v1/suppliers
GET    /api/v1/suppliers/{id}
PUT    /api/v1/suppliers/{id}             (If-Match; every field below except code and id)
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

`PUT` body: `name`, `legalName`, `supplierKind`, `nationalId`, `bin`, `tin`, `tradeLicenseNo`,
`category`, `paymentTermsDays`, `leadTimeDays`, `isPreferred`, `preferredPaymentMethod`,
`bankName`, `bankBranch`, `bankAccountNumber`, `bankRoutingNumber`, `mobileBankingProvider`,
`mobileBankingNumber`, `website`, `notes`. `code` stays immutable, same convention every other
master-data aggregate in this codebase already follows.

## Error codes

`SupplierError`: `SUPPLIER_NOT_FOUND`, `SUPPLIER_CODE_TAKEN`, `SUPPLIER_ORGANIZATION_INACTIVE`,
`SUPPLIER_BIN_TAKEN`, `SUPPLIER_ADDRESS_NOT_FOUND`, `SUPPLIER_CONTACT_NOT_FOUND`. No new codes for
the enum-shaped fields (`supplierKind`, `preferredPaymentMethod`, `mobileBankingProvider`) — invalid
values are a `400` Bean Validation failure at the request boundary, backed by the database `CHECK`,
the same split `catalog`'s enum-shaped fields already use; a business-rule error code is for
something a valid request can still violate, not for "this string isn't one of the allowed values."
Needs a new `SUPPLIER` entry in `ErrorCatalogTest.VALID_PREFIXES` — `PARTNER` is there today from
the abandoned plan and gets removed in the same change, since nothing will ever use it now.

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
- Aggregate invariants as unit tests: negative `paymentTermsDays`/`leadTimeDays` refused; invalid
  `supplierKind`/`preferredPaymentMethod`/`mobileBankingProvider` refused at both the request
  boundary and the raw `CHECK` constraint — mutation-tested (deleted, confirmed red, restored).
- Uniqueness: same supplier code in two organizations allowed, same code twice in one organization
  refused; same BIN twice in one organization refused, same BIN in two organizations allowed.
- Address/contact CRUD: create, update in place with a correct `If-Match`, refuse a stale one
  (412), delete; an address/contact under another organization's supplier is unreachable (404).
- An `INDIVIDUAL` supplier with an NID and no BIN, and a `COMPANY` supplier with a BIN and no NID,
  both round-trip correctly — proving the deliberate non-correlation actually holds, not just that
  nothing crashes.

## How the human verifies it by hand

```bash
# a registered company supplier, paid by bank transfer
curl -s -X POST localhost:8080/api/v1/suppliers \
  -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' \
  -d '{"organizationId":"'$ORG_ID'","code":"AGRO-1","name":"Agro Traders",
       "supplierKind":"COMPANY","bin":"001234567-0202","tin":"123456789012",
       "category":"Packaging","paymentTermsDays":30,"leadTimeDays":5,
       "preferredPaymentMethod":"BANK_TRANSFER","bankName":"Dutch-Bangla Bank",
       "bankBranch":"Gulshan","bankAccountNumber":"1234567890"}'

# an individual raw-milk farmer, paid by mobile banking
curl -s -X POST localhost:8080/api/v1/suppliers \
  -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' \
  -d '{"organizationId":"'$ORG_ID'","code":"FARMER-014","name":"Abdul Karim",
       "supplierKind":"INDIVIDUAL","nationalId":"1990123456789",
       "category":"Raw Milk","leadTimeDays":1,
       "preferredPaymentMethod":"MOBILE_BANKING","mobileBankingProvider":"BKASH",
       "mobileBankingNumber":"01712345678"}'

curl -s -X POST localhost:8080/api/v1/suppliers/$SUPPLIER_ID/addresses \
  -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' \
  -d '{"addressType":"REGISTERED","addressLine1":"House 12, Road 5","addressCity":"Dhaka",
       "addressCountry":"BD"}'

# same supplier id, viewed from a different organization — expect 404 SUPPLIER.NOT_FOUND
curl -s localhost:8080/api/v1/suppliers/$SUPPLIER_ID -H "Authorization: Bearer $OTHER_ORG_TOKEN"

# invalid enum value — expect 400
curl -s -X POST localhost:8080/api/v1/suppliers \
  -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' \
  -d '{"organizationId":"'$ORG_ID'","code":"BAD-1","name":"Bad Method",
       "preferredPaymentMethod":"CRYPTO"}'
```

## Open questions

None on the original scoping fork (organization-scoped, no roles table) — already confirmed on
plan 06-partner.md. The enriched field set above (individual/company kind, mobile banking, lead
time, preferred flag, category tag) was designed directly against the human's description of this
business's real supplier base rather than guessed from a generic template; flag in review if any of
it doesn't match how sourcing actually works day to day, and it's a column change, not a redesign.
