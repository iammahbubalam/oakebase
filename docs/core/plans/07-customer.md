# Plan 07 — customer

Status: draft for review · 2026-09-08 · no code written yet · supersedes the customer half of
`docs/core/plans/06-partner.md`

## Why, and what's already decided

Phase 2's customer half. Sequenced after `supplier` (plan 06, approved) because Phase 5 (`sales`)
needs `customer` later than Phase 4 (`purchasing`) needs `supplier`. Same split decision as plan
06, recorded in `PROGRESS.md`'s decision log, 2026-09-08: `customer` is a stated future CRM,
`supplier` a stated lean vendor master.

**Confirmed with the human, this round, and it changes this plan substantially from plan
06-partner.md's original customer-role shape:** `customer` is not "master data with a credit
limit" — it is the actual foundation of a mid-level CRM, built now, not sketched for later.
Concretely, three real, near-term requirements came out of that conversation:

1. **Not every row is a paying customer yet.** A new contact — someone visited, someone who reached
   out, someone who hasn't bought anything — is entered the same day it's known, and may or may not
   ever convert. The module needs a real notion of *where in the relationship* a party is, not just
   "exists" vs "archived."
2. **The e-commerce integration (later) will create customer rows too**, not just staff. Whatever
   comes from the web store needs to land in the same table as a walk-in or a sales-visit contact,
   distinguishable by where it came from, and matchable against the store's own id so a repeat
   sync doesn't create duplicates.
3. **A customer relationship has a history** — visits, calls, notes — not just a current snapshot.
   "I visited a customer" or "I reached out to a new prospect" needs somewhere to live.

**What "mid-level CRM" means here, deliberately, and what it doesn't:** a real pipeline state, a
source/origin, an owner, and a dated activity log are the load-bearing parts of any CRM and cost
little to build correctly now, on a table that has to exist anyway. Campaign management, marketing
consent/opt-in tracking, lead scoring, task/reminder scheduling, configurable pipeline stages, and
deduplication/merge tooling are real CRM features too, but nobody has asked for any of them yet and
each is its own genuine subsystem — building them speculatively is exactly the abstraction-before-a-
second-use-case mistake `CLAUDE.md` rules out. They're named explicitly under "out of scope" rather
than silently dropped, so the gap is a decision, not an oversight.

**Two axes, kept separate on purpose:** `status` (`ACTIVE`/`ARCHIVED`) already means "is this row
usable at all" everywhere else in the codebase — soft-delete-shaped, same as `product`, `supplier`,
`branch`. Where a party sits in the relationship (lead → prospect → customer → inactive) is a
different question entirely — an `ARCHIVED` row and a `CUSTOMER`-stage row are independent facts.
Conflating them into one status column would mean "this contact turned out to be a dead end" and
"someone deleted this record by mistake" look identical, which they are not. So this plan adds a
second column, `stage`, rather than overloading `status`.

**Reused unchanged from plan 06-partner.md / mirrored from plan 06-supplier.md:**

- **Organization-scoped.**
- **Address and contact as their own child entities**, own identity, own `@Version`.
- **No `partner_role` table** — a customer is just a customer; `credit_limit` and
  `payment_terms_days` are direct columns (spec §4.3, unchanged by the split: *"A customer's credit
  limit is Partner [now Customer] policy. A customer's credit exposure is an Accounting query. The
  check reads both."* `accounting`, Phase 3, owns the exposure; this module only ever owns the
  ceiling — rule 1 stays intact regardless of how much richer this module gets otherwise).
- **`category` as a free descriptive tag**, not a lookup table — same restraint as `supplier`'s
  `category`, upgradeable later if it ever needs structural querying.

## In scope

- `customer` schema: `customer`, `customer_address`, `customer_contact`, `customer_interaction`.
- Full vertical slice for `Customer`: aggregate, repository, service (permission + scope), REST
  endpoints, ETag/`If-Match` on mutations, request/view records.
- **Pipeline stage as a small, explicit state machine** on the aggregate: `LEAD` → `PROSPECT` →
  `CUSTOMER`, with `INACTIVE` reachable from any stage and `reactivate()` returning to the funnel.
  Optional-step, not mandatory sequence — `qualify` (LEAD→PROSPECT) can be skipped; `convert` is
  legal directly from `LEAD` (a walk-in who just buys, no separate "prospect" period). This is a
  configurable-optional document-shaped state machine, not a workflow engine (`CLAUDE.md`'s
  distinction) — four states, four commands, nothing configurable beyond that.
- **Source tracking**: `MANUAL` (staff-entered, default), `ECOMMERCE`, `REFERRAL`, `WALK_IN`,
  `CAMPAIGN`, `OTHER` — plus `external_reference`, a nullable, organization-unique slot for "the
  e-commerce platform's own id for this customer," so a future sync can upsert idempotently instead
  of creating duplicates on every re-sync. **The sync/webhook mechanism itself is out of scope
  here** — there is no e-commerce integration to sync with yet — but the column and its uniqueness
  exist now so that landing is a service call, not a schema change, when that integration is built.
- **Ownership**: `assigned_to`, a nullable, unconstrained reference to an `identity` user id (rule
  4 — cross-module, plain `uuid`, no FK) — who's responsible for this relationship. A regular
  editable field, not a state transition.
- **Interaction log**: `customer_interaction` — a dated record of a visit, call, email or meeting,
  with its own free-text notes. Its own child entity (own identity, own `@Version`), the same shape
  `customer_address`/`customer_contact` already use — reused rather than invented.
- Published `api/query`: `CustomerQuery` (existence, active status, organization) and
  `CreditPolicyQuery` (a customer's credit limit — the one method the sales flow, spec §10.2,
  actually needs). Neither grows beyond what's actually called yet.
- `CustomerPermission`: `CUSTOMER_READ`, `CUSTOMER_MANAGE`, checked at
  `ScopeRef.organization(organizationId)`.

## Out of scope

- **Credit exposure** — an `accounting` query over the general ledger once it exists (Phase 3).
  `customer` never stores a balance (rule 1).
- **The e-commerce sync/webhook itself** — `external_reference`'s column and uniqueness exist;
  the integration that populates it does not, and isn't designed here.
- **Campaign management, marketing consent/opt-in, lead scoring, task/reminder scheduling,
  configurable pipeline stages, deduplication/merge tooling** — all real CRM features, none
  requested yet, each a genuine subsystem of its own. Naming them here so the absence is legible as
  a decision, not a gap nobody noticed.
- **Payment history, statements, aging** — `accounting`/`sales` territory.
- **The dual-role case** (a party that is both customer and supplier) — two disconnected records,
  per the split decision.
- Multi-currency terms, quotations tied to a customer.

## Schema — `V8__customer.sql`

```sql
CREATE SCHEMA IF NOT EXISTS customer;  -- already declared in V1; CREATE TABLE targets it directly

-- Organization-scoped. The foundation of a future CRM, built for real now: a pipeline stage
-- distinct from status, a source (including e-commerce, for the not-yet-built integration to land
-- in later without a schema change), an owner, and an activity log. Plan: docs/core/plans/07-customer.md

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
    -- lookup table, same restraint as supplier.category; upgradeable later if it ever needs to be
    -- queried structurally rather than just displayed and filtered on directly.
    category           varchar(50),
    -- The identity.user id of whoever owns this relationship. Cross-module, plain uuid, no FK
    -- (rule 4) — validity, if ever checked, is a service-level call to identity's published api.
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

-- ---------------------------------------------------------------- customer_interaction
--
-- The relationship's history — a visit, a call, an email, a meeting. Own identity, genuinely
-- edited in place (fixing a typo in a note shortly after logging it), same shape as address/contact
-- rather than a new append-only ledger — this is a CRM activity note, not one of the five ledgers
-- rule 3 names, so ordinary master-data-child mutability is the right weight, not REVOKE UPDATE.

CREATE TABLE customer.customer_interaction
(
    id               uuid PRIMARY KEY DEFAULT uuidv7(),
    customer_id      uuid        NOT NULL REFERENCES customer.customer (id) ON DELETE CASCADE,
    interaction_type varchar(20) NOT NULL,
    -- When the visit/call/meeting actually happened — distinct from created_at, because an
    -- interaction is often logged after the fact (rule 9: this system owns "when it happened"
    -- separately from "when we were told").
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
```

No FK from `customer.organization_id` to `organization.organization` — cross-module reference,
plain `uuid`, no constraint (rule 4). Validity checked in the service against `organization`'s
published `api/query`.

## Aggregates and invariants

| Aggregate | Invariants |
|---|---|
| `Customer` | Code unique within its organization; BIN unique within its organization when present; `externalReference` unique within its organization when present; `stage` one of the four declared values, mutated only through `qualify()`/`convert()`/`deactivate()`/`reactivate()` (see the transition table below), never a raw setter; `convertedAt` set exactly once, on the first transition into `CUSTOMER`, and never cleared by a later stage change; `creditLimit`/`paymentTermsDays`, when present, are not negative. |
| `CustomerAddress` | Belongs to exactly one customer, and that customer must belong to the caller's own organization; `addressType` one of the four declared values. |
| `CustomerContact` | Belongs to exactly one customer; `name` required. |
| `CustomerInteraction` | Belongs to exactly one customer, same organization check as address/contact; `interactionType` one of the five declared values; `occurredAt` required (no default — it is a fact about the world the caller must state, not "now" by convention, since a visit is often logged after the fact). |

**Stage transitions — inferred, not asked about, because it's a small and easily-corrected design
choice, not a fork the human needed to settle up front:**

| From | Command | To | Notes |
|---|---|---|---|
| `LEAD` | `qualify()` | `PROSPECT` | Optional step — `convert()` may skip straight past it. |
| `LEAD`, `PROSPECT`, `INACTIVE` | `convert()` | `CUSTOMER` | Sets `convertedAt` only if not already set. Idempotent from `CUSTOMER` itself — calling it again is a no-op, not an error, matching this codebase's general idempotent-command preference. |
| any stage | `deactivate()` | `INACTIVE` | Idempotent from `INACTIVE` itself. |
| `INACTIVE` | `reactivate()` | `LEAD` | Always returns to the top of the funnel rather than trying to guess where they left off — the safer, simpler default. Flag in review if a returning customer should instead resume as `PROSPECT` or `CUSTOMER`; a one-line change if so. |

`qualify()` from anything but `LEAD`, and `reactivate()` from anything but `INACTIVE`, are refused
with `CUSTOMER.INVALID_STAGE_TRANSITION` (carrying the actual current stage in the error detail).

## API surface

```
GET    /api/v1/customers?organizationId=&stage=
POST   /api/v1/customers
GET    /api/v1/customers/{id}
PUT    /api/v1/customers/{id}             (If-Match; every field except code, id, stage, convertedAt)
POST   /api/v1/customers/{id}/archive
POST   /api/v1/customers/{id}/activate

POST   /api/v1/customers/{id}/qualify     (LEAD -> PROSPECT)
POST   /api/v1/customers/{id}/convert     (-> CUSTOMER)
POST   /api/v1/customers/{id}/deactivate  (-> INACTIVE)
POST   /api/v1/customers/{id}/reactivate  (INACTIVE -> LEAD)

GET    /api/v1/customers/{id}/addresses
POST   /api/v1/customers/{id}/addresses
PUT    /api/v1/customers/{id}/addresses/{addressId}      (If-Match)
DELETE /api/v1/customers/{id}/addresses/{addressId}

GET    /api/v1/customers/{id}/contacts
POST   /api/v1/customers/{id}/contacts
PUT    /api/v1/customers/{id}/contacts/{contactId}       (If-Match)
DELETE /api/v1/customers/{id}/contacts/{contactId}

GET    /api/v1/customers/{id}/interactions
POST   /api/v1/customers/{id}/interactions
PUT    /api/v1/customers/{id}/interactions/{interactionId}  (If-Match)
DELETE /api/v1/customers/{id}/interactions/{interactionId}
```

`stage`/`convertedAt` are read-only on `PUT` — reachable only through the four commands above, the
same "state transitions are commands, not a field assignment" rule every document in this codebase
follows. `?stage=` on the list endpoint is the first genuinely CRM-shaped query this module has:
"show me my leads."

`PUT /customers/{id}` body: `name`, `legalName`, `bin`, `source`, `externalReference`, `category`,
`assignedTo`, `creditLimit`, `paymentTermsDays`, `notes`. `code` stays immutable.

## Error codes

`CustomerError`: `CUSTOMER_NOT_FOUND`, `CUSTOMER_CODE_TAKEN`, `CUSTOMER_ORGANIZATION_INACTIVE`,
`CUSTOMER_BIN_TAKEN`, `CUSTOMER_EXTERNAL_REFERENCE_TAKEN`, `CUSTOMER_INVALID_STAGE_TRANSITION`,
`CUSTOMER_ADDRESS_NOT_FOUND`, `CUSTOMER_CONTACT_NOT_FOUND`, `CUSTOMER_INTERACTION_NOT_FOUND`. No
code for an invalid `source`/`interactionType` value — a `400` Bean Validation failure at the
request boundary, backed by the database `CHECK`, same split as `supplier`'s enum-shaped fields.
Needs a new `CUSTOMER` entry in `ErrorCatalogTest.VALID_PREFIXES`.

## Permissions

`CustomerPermission`: `CUSTOMER_READ`, `CUSTOMER_MANAGE`. Managing a customer's addresses,
contacts, interactions and stage all fall under `CUSTOMER_MANAGE` — no separate permission per
sub-resource, same reasoning `supplier`/`catalog` already use. Checked at
`ScopeRef.organization(organizationId)`; a customer is loaded then authorized
(`requireReadable`/`requireManageable`), same shape `Category`/`Product`/`Supplier` use.

## Tests, and which of the nine they touch

- **Test 6, sixth module:** a customer created in organization A is invisible (`NOT_FOUND`, not
  `FORBIDDEN`) through organization B's endpoints.
- Every `api/query` method (`CustomerQuery`, `CreditPolicyQuery`) gets a test seeded with raw SQL.
- Stage machine as unit tests, each mutation-tested (deleted, confirmed red, restored): `qualify()`
  from `LEAD` succeeds and from anywhere else is refused; `convert()` succeeds from `LEAD`,
  `PROSPECT` and `INACTIVE`, is a no-op from `CUSTOMER`, and sets `convertedAt` exactly once — a
  second `convert()` after a `deactivate()`/`reactivate()` cycle does **not** move the original
  timestamp; `deactivate()` succeeds from every stage; `reactivate()` succeeds only from `INACTIVE`.
- Other aggregate invariants: negative `creditLimit`/`paymentTermsDays` refused.
- Uniqueness: same customer code in two organizations allowed, same code twice in one organization
  refused; same BIN twice in one organization refused, same BIN in two organizations allowed; same
  `externalReference` twice in one organization refused (the future sync's whole reason for being),
  same reference in two organizations allowed.
- Address/contact/interaction CRUD: create, update in place with a correct `If-Match`, refuse a
  stale one (412), delete; a child row under another organization's customer is unreachable (404).
- `GET /customers?stage=LEAD` returns only leads, proven against a fixture with at least one row in
  every stage — the query this whole design exists to answer correctly.
- `CreditPolicyQuery.creditLimitOf` returns the stored limit, or empty for an archived/nonexistent
  customer.

## How the human verifies it by hand

```bash
# a fresh lead — someone reached out, nothing sold yet
curl -s -X POST localhost:8080/api/v1/customers \
  -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' \
  -d '{"organizationId":"'$ORG_ID'","code":"LEAD-014","name":"Rahim General Store",
       "source":"WALK_IN","category":"Retail","assignedTo":"'$SALES_REP_USER_ID'"}'
  # -> stage: LEAD, convertedAt: null

# log the visit that created it
curl -s -X POST localhost:8080/api/v1/customers/$CUSTOMER_ID/interactions \
  -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' \
  -d '{"interactionType":"VISIT","occurredAt":"2026-09-08T10:00:00Z",
       "notes":"Interested in weekly milk delivery, wants pricing for 50L/week"}'

# a few days later, it is going somewhere
curl -s -X POST localhost:8080/api/v1/customers/$CUSTOMER_ID/qualify \
  -H "Authorization: Bearer $ADMIN_TOKEN"   # -> stage: PROSPECT

# they place a first order — converts
curl -s -X POST localhost:8080/api/v1/customers/$CUSTOMER_ID/convert \
  -H "Authorization: Bearer $ADMIN_TOKEN"
  # -> stage: CUSTOMER, convertedAt: 2026-09-08T...

# an e-commerce customer landing in the same table, matched by the store's own id
curl -s -X POST localhost:8080/api/v1/customers \
  -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' \
  -d '{"organizationId":"'$ORG_ID'","code":"ECOM-0091","name":"Salma Begum",
       "source":"ECOMMERCE","externalReference":"shopify-cust-88213","stage":"CUSTOMER"}'

# re-syncing the same e-commerce customer — expect 409 CUSTOMER.EXTERNAL_REFERENCE_TAKEN,
# which is exactly what a future sync's find-or-create logic checks for
curl -s -X POST localhost:8080/api/v1/customers \
  -H "Authorization: Bearer $ADMIN_TOKEN" -H 'Content-Type: application/json' \
  -d '{"organizationId":"'$ORG_ID'","code":"ECOM-0092","name":"Salma Begum (dup)",
       "source":"ECOMMERCE","externalReference":"shopify-cust-88213"}'

# the pipeline view
curl -s "localhost:8080/api/v1/customers?organizationId=$ORG_ID&stage=LEAD" \
  -H "Authorization: Bearer $ADMIN_TOKEN"

# same customer id, viewed from a different organization — expect 404 CUSTOMER.NOT_FOUND
curl -s localhost:8080/api/v1/customers/$CUSTOMER_ID -H "Authorization: Bearer $OTHER_ORG_TOKEN"

# qualifying an already-converted customer — expect 409 CUSTOMER.INVALID_STAGE_TRANSITION
curl -s -X POST localhost:8080/api/v1/customers/$CUSTOMER_ID/qualify \
  -H "Authorization: Bearer $ADMIN_TOKEN"
```

## Open questions

One inferred design choice, flagged rather than blocking: `reactivate()` always returns an
`INACTIVE` customer to `LEAD` rather than trying to resume `PROSPECT` or `CUSTOMER`. Chosen for
simplicity — a one-line change in the aggregate if a returning customer should skip back to where
they left off instead. Everything else (organization scoping, no roles table, `category` as a free
tag, `credit_limit` staying a direct column) is a direct continuation of decisions already confirmed
with the human on plan 06-partner.md and reaffirmed in the split decision.
