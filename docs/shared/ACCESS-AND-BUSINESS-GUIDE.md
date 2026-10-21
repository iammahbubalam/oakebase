# Access and business guide — what the frontend must know

Written by the backend for every frontend session (human or AI). It is the long answer to two questions:
**who may do what, where** (access control), and **what the business actually does** (documents, rules,
ledgers). Read it once end to end before building or changing any screen that shows, hides or sends an
action. Re-read §3 and §7 before touching `web/src/domain/access.ts`.

| | |
|---|---|
| Status of this file | Authoritative as of **2026-10-16**, after core plans 25–28 (locations and org units, stock → ledger, business dates, stock counts) |
| Source of truth for exact codes | `docs/core/api/permission-catalog.md`, `docs/core/api/error-catalog.md`, `/v3/api-docs` — **generated from the code**; if this file and a catalog disagree, the catalog wins and this file has a bug (open a thread) |
| Source of truth for behaviour | the integration tests named in the text — each rule below is proven by a test that fails if the rule breaks |
| Owner of this file | backend. The frontend does not edit it; it opens a thread in `docs/shared/` (`README.md`) |

> **The one-line version.** A person holds *permissions* through *roles*, and every role is granted at a *scope*
> (the company, an org unit such as a region, or one location). A grant covers everything beneath it. Every check
> asks *permission AND scope* together, on the server. The UI may hide what would fail; **the server decides**.

---

## 1. The business, in one page

**Oakebase is a single-tenant ERP: one deployment, one business.** That business has one or more *legal companies*
(organizations). Inside a company two independent trees exist:

- **Org units** — *who is responsible*: region → area → branch, department, team. Optional. A one-shop business never sees one.
- **Locations** — *where things physically are*: a shop and its back room, a distribution centre and its cold store, a
  factory and its lines, an office. One tree per company.

The reference customer is a **Bangladeshi food and dairy distributor** (base currency BDT, timezone `Asia/Dhaka`):
buys from farmers and suppliers, stores in warehouses, sells through shops and a wholesale/B2B desk, collects cash
and mobile-banking payments, keeps proper books. The demo company is **DEMO — Padma Distribution Ltd** (`make demo`).

What the system does **today (V1 + plans 25–28)**:

| Area | In | Deliberately not yet |
|---|---|---|
| Catalog | products (+variants), categories, units of measure and conversions, tax codes, selling prices | production / bill of materials (the dairy raw-milk → ghee/butter/cheese case is parked) |
| Customers | customer master, addresses, contacts, interaction log, pipeline stage (lead → customer), credit limit, payment terms, customer-specific prices | a real CRM (campaigns, marketing) |
| Suppliers | lean vendor master, addresses, contacts | supplier portal |
| Purchasing | purchase order → approve → goods receipt → supplier invoice → payment; **direct purchase** (cash, no PO); payment allocation | returns, landed cost |
| Sales | order → confirm (availability, credit, reservation) → delivery → invoice → receipt; **quick sale** (all four in one call); recurring order templates | returns, VAT on invoices (net-only in V1) |
| Inventory | stock ledger, balances, reservations, batches, adjustments, **transfers** between locations (request → dispatch → receive, with in-transit and shortage), **stock counts** | FEFO, serial numbers, bins |
| Accounting | chart of accounts with *roles*, fiscal years/periods (open/closed), manual journals, reversals, trial balance, AR/AP, supplier and customer statements | financial statements, budgets, multi-currency, cost-centre reports |
| Identity | users, roles, scoped assignments, sessions | MFA, SSO, password policy (F-011), service accounts — see §3.12 |

**Money is `NUMERIC(19,4)`, quantity `NUMERIC(19,6)`** and travel as **decimal strings** in JSON. Never parse them into
JavaScript numbers. Every document and ledger movement carries `occurredAt` (when it happened in the business) and a
separate `createdAt` (when the system was told) — never show one as the other.

---

## 2. Vocabulary (use these words on screen)

| Term | Meaning | Not |
|---|---|---|
| **Organization** | the legal company; owns the chart of accounts, fiscal years, products, customers | a tenant — there is only one business |
| **Org unit** | a node in the responsibility tree; `kind` is a free label (REGION, AREA, BRANCH, DEPARTMENT, TEAM) used for display only | a rule — no behaviour keys on `kind` |
| **Location** | a physical place; `typeCode` is the business's own word (STORE, WAREHOUSE, SHOWROOM…) — display and filtering only | what it can do |
| **Capability** | what a location *can do*: `HOLD_STOCK`, `SELL`, `RECEIVE` (new strings will arrive — `PRODUCE`, `POS`…; render unknown ones gracefully) | a permission |
| **Permission** | a code `MODULE.ACTION` that a person may hold, e.g. `SALES.SELL` | a job title |
| **Role** | a named set of permissions, belongs to one organization | a place |
| **Assignment** | *role + person + scope*: "Salma holds STORE_MANAGER at Gulshan shop" | |
| **Scope** | `ORGANIZATION`, `ORG_UNIT` or `LOCATION` (+ its id). `BRANCH` and `WAREHOUSE` **no longer exist** (plan 25) | |
| **Super admin** | the single bypass; see §3.5 | a role that lists every permission |
| **Document** | something a person records: order, delivery, invoice, receipt, goods receipt, transfer, count | |
| **Ledger fact** | a journal entry or a stock movement: permanent, append-only, corrected only by a reversal | |

---

## 3. The access model — complete

### 3.1 Principals and sessions

- A **staff account** signs in with `POST /api/v1/auth/login` `{username, password}` and **must send `X-Device-Id`** (a random id the
  client makes once per installation and keeps; without it → `IDENTITY.DEVICE_ID_REQUIRED`). The response carries `accessToken`,
  `refreshToken`, `tokenType: "Bearer"`, `accountId`, `displayName`; it is never cacheable.
- **Access token**: RS256, **15 minutes**, claims identify the account only — **it carries no permissions**. The public key is served at
  `GET /.well-known/jwks.json`.
- **Refresh token**: `POST /api/v1/auth/refresh` `{refreshToken}` with the same `X-Device-Id`. 30-day sliding life, **90-day absolute
  session limit**, **single use and rotated** on every refresh, **bound to the device**.
  - Presenting an *old* refresh token (outside a 30-second grace for a lost response or two tabs refreshing together) or one from
    *another device* **revokes the whole chain** → `IDENTITY.INVALID_SESSION`. Treat it as "sign in again", never retry.
  - `POST /api/v1/auth/logout` `{refreshToken}` is always 204 (idempotent).
- **Lockout**: repeated failures lock the account temporarily; the answer is the same `IDENTITY.INVALID_CREDENTIALS` as a wrong password
  (it never says "locked"). **Rate limit**: 20 attempts a minute per calling address on `/api/v1/auth/**` → 429 `COMMON.RATE_LIMITED` with `Retry-After`.
- `GET /api/v1/me/sessions` lists the caller's sessions; `DELETE /api/v1/me/sessions/{id}` ends one;
  `POST /api/v1/users/{id}/revoke-sessions` (needs `IDENTITY.SESSION_REVOKE`) ends someone else's — a lost phone.
- **Principal types** `STAFF`, `CUSTOMER`, `PARTNER` exist in the contract; **only STAFF has accounts today**. Customer and partner portals are future
  and will arrive as new scope/resolver implementations, not as changes to what is described here.

### 3.2 The rule, exactly

> **A call is allowed when the caller holds the permission at a scope that is the target scope or contains it.** Otherwise it is refused. Nothing else grants anything.

- *Contains* — walking up from the target:
  - **organization** target: that organization only;
  - **org unit** target: the unit, the units above it, then the organization;
  - **location** target: the location, the locations above it, **its effective org unit** (its own, else the nearest ancestor location's)
    and that unit's ancestors, then the organization.
- So: a grant at an **organization** covers everything in it; at an **org unit** covers every location that unit (or a unit beneath it) runs, and
  their sub-locations; at a **location** covers that location and the ones inside it. **Never sideways, never upward, never to a sibling.**
- Default deny at every step: no caller, unknown scope, a location that cannot be found, a missing hierarchy — each narrows access to "exact grant only", never widens it.
- There is **no deny rule and no condition** (§3.12). Grants only add; a person's power is the union of their assignments.
- **Revocation is immediate.** Grants are read from the database on *every* request, not packed into the token. A dismissed employee's next call fails.
  Consequence for the UI: **a session snapshot goes stale** — refresh `/me` after any role/assignment change you cause, on window focus, and whenever a
  write returns 403/404 you did not expect.
- Proven by: `AuthorizationIT`, `ScopedGrantIT`, `ScopeHierarchyIT`, and `ReachEqualsHasIT` (the single-record check and the list filter are proved to agree).

### 3.3 Two keys: the place *can*, the person *may* (rule 18)

An operation at a location needs **both**:

1. the location has the **capability** (`SELL` to start a sale, `RECEIVE` to receive goods, `HOLD_STOCK` for stock to arrive), and
2. the person holds the **permission** at that location (`SALES.SELL`, `PURCHASING.RECEIVE`, `INVENTORY.ADJUST`…).

Capability failures are `409` (the *place* is not set up — the message names the location and the switch to turn on):
`SALES.LOCATION_CANNOT_SELL`, `PURCHASING.LOCATION_CANNOT_RECEIVE`, `INVENTORY.LOCATION_CANNOT_HOLD_STOCK`.
Permission failures are `403`/`404` (§3.6). **Stock can always leave** a location, a started document is never re-checked against a capability, and an already
dispatched transfer is received even if the destination stopped holding stock meanwhile.
**UI consequence:** a "Sell" action needs *both* the grant (`can()`) *and* `capabilities.includes("SELL")`; when only the capability is missing, show the
action disabled with the location's own explanation, not hidden — the fix is in Locations.

### 3.4 Permissions are catalog entries; roles are data

- 51 permissions in 9 modules, **declared in code**, synced into the database at startup (`permission` table; a code that disappears is marked stale and
  cannot be put in a role). `GET /api/v1/roles` / `GET /api/v1/roles/{id}` show a role with its codes. **Codes never change meaning once published.**
- A role is `{code, name, description, permissions[≥1]}` belonging to **one organization** (`POST /api/v1/roles?organizationId=…`, `PUT /roles/{id}`,
  `POST /roles/{id}/archive`). Code is unique and immutable. The system role `SUPER_ADMIN` is platform-wide and immutable.
- The matrix of which permission is checked at which scope is §4. The UI must be generated from, or tested against, the catalog — never a hand-copied list.

### 3.5 Super admin

`superAdmin: true` on `/me` means *every check passes* — an explicit bypass, not a role holding every permission. Their `grants` list is **empty by
design**; **never read an empty list as "may do nothing"** — read the flag. Only a super admin can assign `SUPER_ADMIN`, create/assign any role carrying `IDENTITY.*`, or
create the first organization.

**Nobody below a super admin can reach one** (rules R5/R6, §3.9): super admins are *invisible* to everyone else — absent from `GET /users`, `404` by id — and cannot be administered (password reset, disable, end sessions, remove a role) by an organization admin, however many `IDENTITY.*` permissions that admin holds. **Today a super admin is still an account *of* one organization** (the owner's `admin` belongs to Acme Dairy); a platform-level scope that puts it *above* the organizations is designed (core plan 39) and not built — do not assume a super admin has no `organization` on `/me` yet.

### 3.6 What a refusal looks like — 401, 403, 404

Every error is `{code, message, correlationId, timestamp, details[]}`. **Branch on `code`, never on `message`.** Show `correlationId` in "something went wrong" dialogs; support finds the audit entry by it.

| Status | Code | Meaning | UI |
|---|---|---|---|
| 401 | `COMMON.UNAUTHENTICATED` | no/expired access token | refresh once with the refresh token; if that fails, sign in |
| 401 | `IDENTITY.INVALID_SESSION` | refresh chain dead | go to sign-in, clear client state |
| 401 | `IDENTITY.INVALID_CREDENTIALS` | wrong password, unknown user, disabled **or locked** account — deliberately the same | one generic message |
| 429 | `COMMON.RATE_LIMITED` | too many sign-in attempts | wait `Retry-After` |
| **403** | `COMMON.FORBIDDEN` | the caller can see the thing (or the call names no record) but lacks the permission there | "You don't have permission to do this here." **Never name the missing permission** — the server doesn't, on purpose |
| **404** | the module's *not-found* code (e.g. `SALES.SALES_ORDER_NOT_FOUND`) | the record does not exist **or is outside the caller's scope** — the two answers are identical (rule 16) | "Not found." Do **not** say "no access" — that would reveal the record exists |

Rules that follow:

1. **Reads and transitions by id**: no `READ` at the record's location → **404**, with the same code as an unknown id. With `READ` but without the action → **403**.
2. **Creates that name a location in the body**: an invisible location may answer 403 or 404 depending on the document. The UI must treat **both as "not allowed"** and must not
   present the difference as information.
3. **Lists never refuse for scope**: they return only what the caller reaches. A place outside the reach is an **empty page**, not an error (`?locationId`, `?orgUnitId` only narrow).
4. A blocked action never says how close the caller came. Don't build UI that probes permissions by trying.
5. 403/404 on a write the UI offered means the session snapshot was stale or the scope was misjudged → re-fetch `/me`, re-render, show one calm message. Never retry the same write.
6. Refusals are audited (`SECURITY.PERMISSION_DENIED`: permission, scope type, scope id, principal) in their own transaction, so a refused attempt leaves a trace even though the request rolled back; the 404 that hides an
   out-of-scope record is audited the same way. (Only a super admin can read the log — §3.11.)

### 3.7 `GET /api/v1/me` — the UI's one source of truth

```
{ id, type, displayName, superAdmin,
  organization: { id, code, name, timezone, baseCurrency } | null,
  grants: [ { permission, scopeType, scopeId } ],     // empty for a super admin
  permissions: [ "SALES.SELL", … ] }                   // flat, scope-blind
```

- **Use `grants` to decide buttons and per-record actions. Use the flat `permissions` only to show or hide a whole menu section.** A flat list answers "may I adjust
  stock?" when the real question is "may I adjust stock *at this location*?" — a button decided from it shows where the server refuses.
- `organization` is the caller's own company: the id every organization-scoped request needs, **even for a person whose grants are all at one location** and who therefore cannot
  list organizations. Dates and amounts on screen use its `timezone` and `baseCurrency`.
- **Computing `can(permission, target)` in the client** (replaces the `BRANCH`/`WAREHOUSE` version in `web/src/domain/access.ts`; it only hides, the server decides):
  1. `superAdmin` → true.
  2. Build the target's *container chain* (§3.2): for a location, itself → `parentLocationId` chain → `effectiveOrgUnitId` → `parentOrgUnitId` chain → the organization.
  3. True when any grant has that `permission` and a `(scopeType, scopeId)` in the chain.
  4. The chain comes from `GET /organizations/{id}/locations` (`parentLocationId`, `effectiveOrgUnitId`) and `GET /organizations/{id}/org-units` (`parentOrgUnitId`) — **both are
     filtered to what the caller reaches** - by `ORGANIZATION.LOCATION_READ` / `ORG_UNIT_READ`, **or by acting there** (any grant at or under the place, plan 29), so a location-only person gets their own chain too. Cache them per session and refresh on structure changes.
  5. If the chain is incomplete (no structure-read permission, a freshly created unit), **do not guess "no"** — render the action enabled and let the server answer, handling 403/404 as in §3.6.
  If the exact check is ever needed server-side (e.g. a calculated "effective permissions at this location" endpoint), ask for it with a `GAP` thread rather than faking it.
- Document and list responses name their place as `location: {id, code, name}` (sales: `locationId` + `locationCode`) and carry `orgUnitId` (nullable). Use those for the
  per-record `can()`; don't fetch the location again.

### 3.8 Lists, pickers and "what can I see"

- **Document lists** (`/sales-orders`, `/deliveries`, `/sales-invoices`, `/customer-receipts`, `/goods-receipts`, `/direct-purchases`, `/stock-transfers`,
  `/stock-counts`, `/journal-entries`) return the documents of every location the caller's grants reach, with no need for organization-wide `READ`.
  A regional manager who holds a grant at a region sees the whole region. Filters: `locationId`, `orgUnitId` (the unit **and everything beneath it**, matched
  against the stamp the document carries).
- **Location picker for stock** — `GET /inventory/locations?organizationId&q`: active `HOLD_STOCK` locations the caller may see. A person who may *request* transfers anywhere sees every
  holder (choosing where to ask is the job).
- **Seeing the structure (plan 29, F-012 - fixed):** a place is visible to anyone whose grants reach it - at it, above it, or via the org unit that runs it - **whatever the permission is**, and the org units on the chain above a visible place are visible too (id, name, parent link). So a cashier who holds only `SALES.SELL` + `SALES.READ` at one shop sees that shop, its sub-locations and the units above it in `GET /organizations/{id}/locations` and `/org-units`, and can read them by id; no company-wide lookups role is needed. An **organization-wide grant of something unrelated** (say `CUSTOMER.READ`) reveals nothing; the structure then still needs `ORGANIZATION.LOCATION_READ` / `ORG_UNIT_READ`. Visibility is read-only and a place outside every grant is still the unknown id's 404. Seeing a place is not managing it: a write there by someone who only acts in it is the ordinary 403. The stock picker `GET /inventory/locations` is a separate, stock-specific list (see below) and is unchanged. The system "In transit" location exists per organization but is **excluded from the structure lists by design**.
- Authorization always walks the **current** structure; a document's stamped org unit only feeds the `?orgUnitId` filter, never access.
- A location is *visible* to inventory screens when the caller holds any of `INVENTORY.READ`, `TRANSFER_REQUEST`, `TRANSFER_DISPATCH`, `TRANSFER_RECEIVE`, `COUNT`, `ADJUST` there.
- **Purchase orders are organization-scoped** (they name no receiving place): readable by anyone who may read *any* place of the organization, so the storekeeper who receives against one can open it.
- Customers, suppliers, products, categories, prices, accounts, journals, the trial balance, batches: **organization-scoped** — a location-only grant does not show them. The demo personas also hold a company-wide *lookups* role (§5) because they need customers and products, not because they need to see their own place.

### 3.9 Administering access (screens for admins)

Endpoints: users `GET/POST /users`, `GET /users/{id}`, `POST /users/{id}/password|disable|enable`; roles (§3.4); assignments `GET/POST /users/{accountId}/roles`,
`DELETE /users/{accountId}/roles/{assignmentId}` with `{roleId, scopeType, scopeId}`; `POST` accepts an optional `Idempotency-Key` (a retried grant replays instead of failing as a duplicate).

The seven rules that stop the screens being used to escalate privilege or to strand the platform (`PrivilegeRules` and `RoleAssignmentService`, proved by `PrivilegeEscalationIT` for R1–R4, `SuperAdminProtectionIT` for R5–R6 and `SuperAdminPermanenceIT` for R7):

| Rule | Statement | Error (all 403 unless noted) |
|---|---|---|
| R1 | `IDENTITY.ROLE_ASSIGN` is checked **at the scope being granted** — someone who may staff one location may staff only that location | `COMMON.FORBIDDEN` |
| R2 | You cannot grant a permission you do not hold **at that scope**. Creating/editing a role is checked against everything you hold anywhere; *assigning* it is checked at the scope | `IDENTITY.ROLE_EXCEEDS_YOUR_PERMISSIONS` (does not say which permission) |
| R3 | You cannot assign a role to yourself — another admin must, which puts their name in the audit log | `IDENTITY.CANNOT_ASSIGN_TO_SELF` |
| R4 | `IDENTITY.*` permissions and platform-wide roles are not delegable — super admin only | `IDENTITY.PERMISSIONS_RESTRICTED` |
| R5 | **You may administer an account only if you dominate it** — you hold every grant it holds, at those scopes (equal peers may administer each other); an account that holds `SUPER_ADMIN` can be administered by a super admin only. Applies to password reset, disable, enable, end sessions and **removing** any of its role assignments (removing a platform-wide role needs a super admin, which completes R4 for revoke). Judged on the assignments themselves, so a disabled, locked or role-archived account is not a back door | `404` `IDENTITY.ACCOUNT_NOT_FOUND` (`IDENTITY.ASSIGNMENT_NOT_FOUND` for a role removal) — a refusal never says the account exists; audited as `SECURITY.ADMINISTER_REFUSED` |
| R6 | **Super admins are invisible to anyone who is not one**: left out of `GET /users` and `?q=`, and `GET /users/{id}`, `GET /users/{id}/roles`, `POST /users/{id}/roles` answer as if the account did not exist | `404` `IDENTITY.ACCOUNT_NOT_FOUND` |
| R7 | **The SUPER_ADMIN role is permanent** (owner's rule, 2026-10-20): its assignment cannot be removed through the API by anyone — not by an organization admin, not by another super admin, **not by a super admin from himself** — and the role itself can never be edited, archived or deleted (`IDENTITY.ROLE_IS_SYSTEM`). Taking the power away is a deliberate act on the database, never an endpoint. A caller who may not even see the account still gets the R5 `404`; only a super admin is told why. Ordinary roles are unaffected (a super admin may still withdraw any other role, from himself or others). Related: **nobody disables their own account** (`403` `IDENTITY.CANNOT_DISABLE_SELF`, for everyone) - a super admin can still disable *another* super admin, which is how a compromised owner is neutralised | `409` `IDENTITY.SUPER_ADMIN_ROLE_PERMANENT`; audited as `SECURITY.SUPER_ADMIN_REVOKE_REFUSED` |

Also: the account must belong to the organization the scope lives in (otherwise `IDENTITY.ACCOUNT_NOT_FOUND`, as if absent); an archived role cannot be assigned; a role still assigned cannot be archived
(`IDENTITY.ROLE_IN_USE`, 409); a duplicate assignment is `IDENTITY.ASSIGNMENT_EXISTS` (409); a role must grant ≥1 permission (`IDENTITY.ROLE_EMPTY`, 422); unknown or stale codes are
`IDENTITY.PERMISSION_UNKNOWN`; usernames are unique and immutable (they appear in audit entries).
**UI consequences:**
- The role editor offers only permissions the actor holds (everything for a super admin); the assignment dialog offers only scopes where the actor holds `ROLE_ASSIGN` — but still handle the 403s.
- **A SUPER_ADMIN assignment has no working revoke button to offer**: `DELETE /users/{id}/roles/{assignmentId}` on it answers `409 IDENTITY.SUPER_ADMIN_ROLE_PERMANENT` for everyone who can see it (R7). Hide the control for a row whose `roleCode` is `SUPER_ADMIN`, or show the server's message; never retry.
- **`manageable` is judged by scope, not by seniority**: you can administer an account only if you hold *every* permission it holds, at those scopes (an organization-wide grant covers a location-level one). An administrator whose own role is narrower than a colleague's cannot administer that colleague - show it read-only. In practice keep the organization admin's role a superset of every role the organization's staff are given; roles a non-super-admin creates always are (R2).
- **`UserView.manageable`** (`GET /users`, `/users/{id}`): `false` = the caller has the permission but does not dominate this account — show it read-only (no reset-password / disable / end-sessions / remove-role buttons) and say why. The server decides again on every call; treat the five `404`s above like any not-found, refresh and do not show a raw error. A list of "who holds role X" or a user count excludes super admins for non-super-admins.
- Show the effective result of an assignment ("covers 14 locations") from the structure, never as a promise.
- **Not closed, by design:** two administrators colluding (A grants B, B grants A). That needs an approval workflow, which is a product. It is visible in the audit log; do not imply otherwise.

### 3.10 Changing the structure needs authority over the *container* (rule 21)

Moving, re-typing, switching capabilities on/off, or archiving a location or org unit needs the **manage permission at the container** (parent location, else its org unit, else the
organization) **and, on a move, at the destination** — a location's own manager can edit only name, address, phone, email. Same for `INVENTORY.SETTINGS_MANAGE` (e.g. allow negative stock): a shop
may not switch off its own stock control. Giving a *sub-location* an org unit, or a capability its parent lacks, needs authority over the org unit / the parent's container.
Every structure change writes an audit entry with **before and after**. `LOCATION.IN_USE` (409) blocks archiving while stock, an active reservation, an open transfer, an open sales order, a delivery template,
or goods delivered-but-not-invoiced still use the place; the message lists every blocker — show it verbatim.
Documents **stamp** `locationId` and `orgUnitId` as they were when recorded; a reorganization changes the future, never the past. Never "fix" a historical document's place client-side.

### 3.11 Audit

`GET /api/v1/audit-log` is **super admin only** (the log can hold anything a request carried, so no ordinary permission opens it — do not build an audit screen for other roles). Entries are **append-only**
(the database refuses UPDATE/DELETE, even for the owner). What is recorded today: `SECURITY.PERMISSION_DENIED`; `IDENTITY.LOGIN_SUCCEEDED`, `LOGIN_FAILED`, `ACCOUNT_LOCKED`, `REFRESH_TOKEN_REUSED`,
`REFRESH_DEVICE_MISMATCH`, `SESSION_LIFETIME_REACHED`; `IDENTITY.ROLE_CREATED`, `ROLE_UPDATED`, `ROLE_ASSIGNED`, `ROLE_REVOKED`; `LOCATION.*` and `ORG_UNIT.*` and `LOCATION_TYPE.*` structure changes
(created, updated, moved, capabilities changed, archived, activated — with before/after); `INVENTORY.LOCATION_SETTING_CHANGED`, `INVENTORY.STOCK_COUNT_POSTED`; `ACCOUNTING.PERIOD_REOPENED`. Document postings are
not audit entries — their record is the ledger itself. A screen that shows "who did this" uses the recorded-by field the document's own view carries (where it has one), never something the client supplied.

### 3.12 Honest limits of the model today (so nobody builds on sand)

Rated against SAP, Dynamics 365, NetSuite, Odoo and ERPNext (owner review, 2026-10-16): the **scoped, hierarchical RBAC core and its enforcement discipline are strong**; the following are **not built**:

| Missing | Consequence for the UI |
|---|---|
| Conditions on a grant (amount ceilings, "own records only", document types) | there is no "approve up to 10 000"; do not build a limit field |
| Deny rules | a grant cannot be cancelled by another; to remove power, remove the assignment |
| Field-level security | a user who may read a product may read its cost and price; do not promise hidden columns |
| Time-limited or delegated access | no "valid until"; no cover-for-leave |
| Groups / teams, composite roles | assign each person each role |
| Service accounts, API keys | integrations and POS devices must use a staff account for now |
| MFA, SSO (OIDC/SAML), password policy, SCIM | sign-in is username + password only; **F-011** is open; enforce nothing client-side that the server does not |
| Segregation-of-duties report, approval workflow engine | maker/checker exists only where a document says so (count: `COUNT` enters, `ADJUST` posts; PO: `MANAGE` creates, `APPROVE` approves) |

The owner decides whether and in what order these are built (a hardening plan is proposed, not approved). When one lands, a `CONTRACT` thread will say so; **until then the UI must not imply it exists.**

---

## 4. Permission matrix — what each permission unlocks, and where it is checked

"Scope" = where the server evaluates it. *Org* = at the organization (an org-level grant, or a super admin). *Location* = at the document's / action's location (a grant at that location, an org
unit above it, or the organization covers it). Descriptions are verbatim from the catalog; the endpoints are the ones the code gates.

### Identity
| Permission | Scope | Unlocks |
|---|---|---|
| `IDENTITY.USER_READ` | org | `GET /users`, `/users/{id}` and their role assignments |
| `IDENTITY.USER_MANAGE` | org | create staff accounts, reset passwords, disable/enable |
| `IDENTITY.ROLE_READ` | org | list and view roles with their permission codes |
| `IDENTITY.ROLE_MANAGE` | org | create, edit, archive roles — *what a role may do* |
| `IDENTITY.ROLE_ASSIGN` | **the scope being granted** | grant/revoke an existing role to a user within a scope; cannot change what the role contains |
| `IDENTITY.SESSION_REVOKE` | org | end another user's sessions |

### Organization (structure)
| Permission | Scope | Unlocks |
|---|---|---|
| `ORGANIZATION.READ` | org | view organizations (name, currency, timezone, status) |
| `ORGANIZATION.MANAGE` | org | create, rename, archive organizations — owner-level, normally held by nobody else |
| `ORGANIZATION.LOCATION_READ` | location | view locations (lists are reach-filtered) |
| `ORGANIZATION.LOCATION_MANAGE` | location (name/contact) / **container** (create, move, retype, capabilities, archive) | edit a location; structural changes per §3.10 |
| `ORGANIZATION.LOCATION_TYPE_MANAGE` | org | this company's own location types and their default capabilities (system types are shared, read-only) |
| `ORGANIZATION.ORG_UNIT_READ` | org unit | view org units (lists reach-filtered) |
| `ORGANIZATION.ORG_UNIT_MANAGE` | the unit's parent, else the organization | create, rename, move, archive org units |

### Catalog, customer, supplier (all organization-scoped)
| Permission | Unlocks |
|---|---|
| `CATALOG.PRODUCT_READ` / `PRODUCT_MANAGE` | view; create, edit, archive products and their UoM conversions |
| `CATALOG.CATEGORY_READ` / `CATEGORY_MANAGE` | view; create, rename, archive categories |
| `CATALOG.PRICE_READ` / `PRICE_MANAGE` | view; set a product's current selling price |
| `CATALOG.UOM_READ` / `UOM_MANAGE` | view; create/rename units of measure — **global, affects every organization** |
| `CATALOG.TAX_CODE_READ` / `TAX_CODE_MANAGE` | view; create/rename tax codes — **global** |
| `CUSTOMER.READ` / `CUSTOMER.MANAGE` | view customers, addresses, contacts, interactions; create/edit/archive, pipeline stage (qualify, convert, deactivate, reactivate), addresses, contacts, interaction log |
| `CUSTOMER.LOCATE` | set or clear the map location of an **existing** customer address (a delivery man or field rep correcting a pin) without being able to edit, archive or re-stage customers; `CUSTOMER.MANAGE` also allows it |
| `SUPPLIER.READ` / `SUPPLIER.MANAGE` | view; create/edit/archive suppliers, addresses, contacts |

### Inventory
| Permission | Scope | Unlocks |
|---|---|---|
| `INVENTORY.READ` | location | balances, movement ledger, transfers, counts at the location |
| `INVENTORY.ADJUST` | location (adjustments, **seeing a count's book quantity, posting a count**); **org** (create/block/activate a batch) | manual stock adjustment (opening balance, wastage, damage, recount); posts to the ledger (plan 26) |
| `INVENTORY.COUNT` | location | open, fill in and cancel a stock count. **Posting also needs `ADJUST`.** Without `ADJUST` the sheet is *blind* (no "should be" column) |
| `INVENTORY.TRANSFER_REQUEST` | the **receiving** place (also cancelling your request) | ask for stock to be sent |
| `INVENTORY.TRANSFER_DISPATCH` | the **sending** place | send stock out; refuse a request |
| `INVENTORY.TRANSFER_RECEIVE` | the **receiving** place | confirm arrival; a shortage becomes a transit loss. An *instant* transfer needs dispatch at the source **and** receive at the destination |
| `INVENTORY.SETTINGS_MANAGE` | the location's **container** | allow-negative-stock setting (§3.10) |

### Purchasing
| Permission | Scope | Unlocks |
|---|---|---|
| `PURCHASING.READ` | org (PO, supplier invoices, payments, statements) / location (goods receipts, direct purchases) | view |
| `PURCHASING.MANAGE` | org | create a PO; cancel or close one |
| `PURCHASING.APPROVE` | org | approve a DRAFT PO — committing the business to buy |
| `PURCHASING.RECEIVE` | location | goods receipt against an approved PO, and its reversal; the location must `RECEIVE` |
| `PURCHASING.DIRECT_PURCHASE` | location | informal purchase with no PO (a storekeeper buying milk off a farmer's cart); creates a payable, settled later by `PAY` |
| `PURCHASING.INVOICE` | org | record a supplier's invoice against goods already received |
| `PURCHASING.PAY` | org | record a payment to a supplier |

### Sales
| Permission | Scope | Unlocks |
|---|---|---|
| `SALES.READ` | location (documents, templates) / org (customer statement, customer prices) | view orders, deliveries, invoices, receipts, templates |
| `SALES.SELL` | location | the whole sale-making capability: create + **confirm** an order, record a delivery (and reverse it), a sales invoice, a prepared recurring draft, or a **quick sale**; the location must `SELL` |
| `SALES.RECEIVE` | location | record a customer payment (also needed for a quick sale that is paid now) |
| `SALES.MANAGE` | location | **cancel or close** an order — an administrative correction, distinct from selling |
| `SALES.MANAGE_PRICES` | org | set a customer's own price from a given moment |
| `SALES.MANAGE_TEMPLATES` | location | create, update, pause, resume, archive a recurring order template |

### Accounting (all organization-scoped)
| Permission | Unlocks |
|---|---|
| `ACCOUNTING.READ` | chart, fiscal calendar, journal entries, ledger, trial balance |
| `ACCOUNTING.POST` | post a manual journal entry; reverse one (not one a document owns). A manual entry can never post to inventory, goods-received-not-invoiced or a tax account |
| `ACCOUNTING.CONTROL_ADJUST` | in addition to `POST`: adjust a customer's receivable or a supplier's payable by a manual entry that names the customer / supplier |
| `ACCOUNTING.MANAGE_ACCOUNTS` | create/rename/archive accounts, set their roles, create fiscal years |
| `ACCOUNTING.CLOSE_PERIOD` | close a fiscal period, and reopen one |

**Reading the matrix correctly:** `READ` at a location is also what makes a document *visible* (the 404 rule). Holding `SELL` without `READ` at the same place yields a person who can start a
sale but whom the server treats as blind to it — grant them together (the demo roles do).

---

## 5. Personas — the acceptance script for every permission-aware screen

`make demo` builds the company **DEMO — Padma Distribution Ltd** and prints one login per persona (passwords are random and kept in a git-ignored state file). The same table is the checklist for
"does this screen respect scope?" — sign in as each and walk the screen.

The demo structure the personas live in: org unit **Region Dhaka** operates *Dhaka Wholesale* (WHS), *Central Warehouse* (CENTRAL), *Cold Storage*, the *Manufacturing Wing* and *Head Office*; beneath it sits
**Area Gulshan** → **Gulshan Branch**, which operates *Gulshan Shop* (GUL) — so the shop is reached through two levels of org unit. **Region Chattogram** operates *Chattogram Shop* (CTG). A grant at Region Dhaka therefore
reaches everything Dhaka runs, *including* Gulshan Shop through the nested units, and nothing in Chattogram. This nesting is the case your `can()` chain must get right.

| Login | Roles (scope) | Must see and do | Must **not** |
|---|---|---|---|
| `admin` | `SUPER_ADMIN` | everything | — (grants list is empty by design) |
| `demo.manager` | LOOKUPS (org) + STORE_MANAGER (**Wholesale store**) | sell, deliver, invoice, receive money, cancel/close orders, adjust and move stock, receive goods **at the wholesale store**; read customers, products, locations company-wide | another shop's documents (404), anything accounting |
| `demo.shop` | LOOKUPS (org) + STORE_MANAGER (**Gulshan shop**) | the same, at Gulshan only | Chattogram, wholesale, central warehouse documents |
| `demo.counter` | LOOKUPS (org) + COUNTER (**Chattogram counter**) | quick sales, take payment, read stock, *request* transfers — at Chattogram | adjusting stock, cancelling/closing orders, dispatching, receiving goods |
| `demo.store` | LOOKUPS (org) + STOREKEEPER (**Central warehouse**) | adjust stock, transfers (request/dispatch/receive), receive goods, direct purchase — at the central warehouse | selling, accounting |
| `demo.region` | LOOKUPS (org) + REGIONAL_MANAGER (**Dhaka org unit**) | read sales and stock and run transfers for **every location under Dhaka**, and their sub-locations | Chattogram (outside the region); selling, adjusting |
| `demo.dc` | LOOKUPS (org) + STORE_MANAGER (**Central DC**) | the distribution centre's own B2B desk: sells there because its `SELL` capability is on | other places |
| `demo.accounts` | ACCOUNTANT (**organization**) | journals, period close, trial balance, PO approve/manage, supplier invoice and payment, customer receipts, read documents everywhere | stock adjustments, creating users/roles |

**A delivery man's role (not seeded in the demo):** `SALES.READ` at the location(s) he delivers from **and** `CUSTOMER.READ` on the organization (so `deliveryPoint` is returned and "Open in Maps" has something to open), plus `CUSTOMER.LOCATE` if he may correct a pin at the door. `SALES.READ` alone shows the delivery list without the pins by design.

`LOOKUPS` = `ORGANIZATION.READ`, `LOCATION_READ`, `ORG_UNIT_READ`, `CATALOG.PRODUCT_READ`, `CATEGORY_READ`, `PRICE_READ`, `UOM_READ`, `CUSTOMER.READ`, `SUPPLIER.READ`: without it a location-only person cannot pick
a customer or product. Each persona is a test of *scope*, not just *permission*.

---

## 6. Business flows and their rules

### 6.1 Purchase to pay
`PO (DRAFT) → approve → [goods receipt]* → supplier invoice → [payment]*` — plus `direct purchase` outside the chain.
- **PO**: `DRAFT → APPROVED → PARTIALLY_RECEIVED → RECEIVED | CLOSED | CANCELLED`. Over-receipt is refused (zero tolerance). Creating needs `MANAGE`, approving needs `APPROVE` (a different permission — a
  buyer need not be the approver).
- **Goods receipt** (at a location that can `RECEIVE`): stock arrives, **`Dr Inventory / Cr GRNI`**; reversed by a mirrored GRN, never edited.
- **Supplier invoice** (the supplier must hold a BIN; cost validated against the goods-receipt line): **`Dr GRNI, Dr VAT Input / Cr Accounts Payable`**.
- **Payment**: always names the one document it settles and by how much (`paidDocumentType`/`paidDocumentId`); partial, then full, over time; overpaying the remainder is refused
  (`ACCOUNTING.ALLOCATION_EXCEEDS_REMAINING_BALANCE`); reversing an entry that a payment already settled is refused (`ACCOUNTING.ENTRY_HAS_ALLOCATIONS`). **`Dr AP / Cr Bank`**.
- **Direct purchase**: creates a payable at once and never settles at creation (no payment method on the record); settle it with a payment.
- `GET /suppliers/{id}/statement`: every purchase and payment in order, with an opening balance, built from the ledger.

### 6.2 Order to cash
`sales order (DRAFT) → confirm → [delivery]* → invoice → [receipt]*` — or one **quick sale**.
- **Confirm** is one synchronous transaction: availability check, **credit exposure vs the customer's `creditLimit`** (409 `SALES.CREDIT_LIMIT_EXCEEDED`), and reservation of stock — an event never enforces any of it.
- **Delivery**: consumes the reservation, issues stock, **`Dr COGS / Cr Inventory`** at moving weighted-average cost; a delivery reverses with a mirrored delivery.
- **Sales invoice**: **`Dr Accounts Receivable / Cr Revenue`**, *net only* — **VAT output is not posted in V1** (owner decision; parked in `docs/core/research/vat-tax-architecture.md`). Do not show a VAT line as if it were booked.
- **Customer receipt**: **`Dr Bank / Cr Accounts Receivable`** plus an allocation to the named invoice; partial payments allowed.
- **Quick sale** (`POST /sales-orders/quick-sale`): order + delivery + invoice (+ receipt if `amountPaidNow` is sent) in one call. Needs `SELL`, `READ` **and** (if paid now) `RECEIVE` at the shop.
- **Where to deliver (plan 31):** a customer address can carry a map point (`point`: latitude, longitude, how it was captured - `MANUAL`, `DEVICE`, `MAP`, `LINK` - the phone's accuracy, who and when). It is set by its own commands (`PUT`/`DELETE /customers/{id}/addresses/{addressId}/point`, `If-Match`), never by editing the address text. Sales orders, deliveries and the due-delivery list carry `deliveryPoint {latitude, longitude}` **only for a caller who also holds `CUSTOMER.READ`** (a pin is address data; a `SALES.READ`-only caller gets `null`, so a delivery man's role needs both) (the customer's default shipping address, else the default address, else a shipping address, else any address with a point; `null` when none). The web builds the link that opens a maps app (`https://www.google.com/maps/search/?api=1&query=<lat>,<lng>`) - no key, nothing sent to Google by the backend. Impossible values (latitude outside ±90, longitude outside ±180, exactly 0,0, accuracy outside 0..100000) are a 422 `CUSTOMER.GEO_POINT_INVALID`; the request bounds the digits (a phone's fifteen decimals are fine, an exponent is a 400). Coordinates can be a private person's home: show them only where the address is already shown.
- **The day an order is for (plan 32):** `POST /sales-orders` takes an optional `scheduledFor` (a date): the day the goods are wanted, beside `occurredAt`, the day the order was taken. It must not be before the order's own day (in the organization's timezone) nor more than 366 days after it (`SALES.DELIVERY_DATE_INVALID`). The next-day demand view and the price of a line sent without a price follow it. Standing-order drafts already carry it. It cannot be changed once recorded (cancel and record again). A hand-made order is **never linked to a standing order**: `sourceTemplateId` is not accepted on `POST /sales-orders` or the quick sale (a body carrying it is a 400); only preparing a draft (`due/drafts`) sets that link, and responses still show it.
- **Passwords and authorship (plan 33):** a new or changed password must be at least 8 characters and at most 72 bytes, not a common password, not containing the username, not one repeated character or a plain run; otherwise `422 IDENTITY.PASSWORD_TOO_WEAK` (login is never checked against the rule). Journal entries and the nine documents carry `createdBy` (the recording person's id, `null` for system-written). The API docs exist only in the `dev` profile. See thread B-013.
- **Finding a document and its unit (plan 34):** every document list takes `q` (the document number contains the text, case-insensitive; a supplier invoice also matches the supplier's own number) and narrows only within what the caller may already see; sales orders also filter by `customerId`, purchase orders by `supplierId`. Quantities on lines and stock rows are in the product's base unit; `baseUomCode` says which, `uomCode` is the unit they were entered in. See thread B-014.
- **Cancel / close** an order is `SALES.MANAGE` at the order's location — separate from selling.
- **Customer prices**: a customer's own price (from a date) beats the catalog price; an unpriced draft line resolves at confirm.
- **Recurring order templates**: master data that *prepares drafts* for a delivery date (`/due`, `/due/drafts`); a prepared draft is dated on its **future delivery date** (legitimate, not a ledger fact). No scheduler posts anything by itself.
- **Next-day demand (plan 30):** `GET /sales/demand?organizationId&date` sums, per place and product in the base unit, the standing orders due with no draft yet (`subscription`), orders in DRAFT (`drafted`) and what confirmed orders still have to deliver (`committed`), against what is free on the shelf; `shortfall` is per place and never netted across places. Read-only and scoped by `SALES.READ`; "prepare all" is the existing `due` + `due/drafts` pair. It is advice, not a reservation. `date` outside the years 2000-2200 is a 400 `COMMON.VALIDATION_FAILED`; a standing order in a unit with no conversion to the product's base unit surfaces as `PRODUCT.CONVERSION_NOT_DEFINED`.
- `GET /customers/{id}/statement`: invoices, receipts, running balance.

### 6.3 Inventory
- **Stock lives at locations that can `HOLD_STOCK`.** Balances are never a stored field on a product; quantity is the replay of the append-only `stock_movement` ledger (tests 2 and 10).
- **Adjustment** (`POST /inventory/adjustments`, `INVENTORY.ADJUST`): reasons — in: `OPENING_BALANCE`, `CUSTOMER_RETURN`, `RECOUNT`, `OTHER`; out: `WASTAGE`, `DAMAGE`, `PROCESS_LOSS`, `EXPIRY`, `THEFT`, `RECOUNT`, `OTHER` (`TRANSIT_LOSS` is the system's own, for a short-received transfer). **It posts a balanced journal entry in the same transaction** (plan 26):
  | Movement | Debit | Credit |
  |---|---|---|
  | in, `OPENING_BALANCE` | Inventory | Opening Balance Equity |
  | in, other reasons | Inventory | Inventory Gain |
  | out, any reason (and a transit loss) | Inventory Loss | Inventory |
  The amount is the database-computed `total_cost` of the movement, so stock and books cannot differ by rounding. Refusals to map (B-004): `ACCOUNTING.PERIOD_CLOSED`, `ACCOUNTING.NO_PERIOD_FOR_DATE`,
  409 `ACCOUNTING.ACCOUNT_ROLE_NOT_MAPPED`. A wrong adjustment is corrected with an *opposite adjustment*; the generic reversal is refused (409 `ACCOUNTING.ENTRY_OWNED_BY_DOCUMENT`).
  Going below zero is refused unless the location allows negative stock (`INVENTORY.SETTINGS_MANAGE`).
- **Transfers** (`/stock-transfers`): `REQUESTED → DISPATCHED → RECEIVED`, or `REJECTED` / `CANCELLED`; or an *instant* transfer. Permission is held at the **receiving** place (request, receive) and the **sending** place (dispatch, reject).
  Goods in transit sit in the organization's system **In transit** location. Received **short** → a transit loss (a posted journal entry, charged to the receiving location). A transfer is stock-ledger only (no GL entry): the
  GL Inventory account is organization-wide; inventory *by org unit* comes from the stock ledger.
- **Stock count** (plan 28, `/stock-counts`): a count of **one location**. `POST` (optionally `prefill: ALL_STOCKED`) opens a draft with the books' quantities; `PUT /{id}/lines` replaces the whole sheet (`If-Match`; omit `countedQuantity` while uncounted,
  `0` means "none found" — **uncounted is not zero**); `POST /{id}/post` posts. The variance is **counted − expected as of the count time** (a sale made after the shelf was counted does not change it) — the user never types a difference.
  One journal entry per count. Posting needs `COUNT` **and** `ADJUST`; a caller without `ADJUST` gets a **blind** sheet (`bookQuantityVisible: false`, no expected/variance/value). A posted or cancelled count is immutable (database trigger).
  `prefill: ALL_STOCKED` needs `INVENTORY.ADJUST` too (it reveals what the books hold), so a counter-only person starts an empty sheet. A product that is not batch-tracked has the nil `batchId` (`00000000-0000-0000-0000-000000000000`), never `null`.
  More found than the books hold at no average cost → `INVENTORY.COUNT_UNIT_COST_REQUIRED` (ask for a unit cost on that line).
- **Reservations** hold stock for confirmed orders; an adjustment may not take stock below what is reserved.
- **Batches**: created, blocked and activated at the organization level (`INVENTORY.ADJUST`); no FEFO yet.

### 6.4 Accounting
- **Double entry, always balanced.** Ledgers (`journal_entry`, `journal_line`, `stock_movement`, `audit_log`, `payment_allocation`) are **append-only at the database**; corrections are reversing entries.
- **Fiscal calendar**: a year contains periods; posting into a closed period or a date no fiscal year covers is refused (`ACCOUNTING.PERIOD_CLOSED`, `NO_PERIOD_FOR_DATE`). Closing/reopening is `CLOSE_PERIOD`.
- **Account roles** (`AR_CONTROL`, `AP_CONTROL`, `INVENTORY`, `GRNI`, `COGS`, `SALES_REVENUE`, `VAT_INPUT`, `VAT_OUTPUT`, `BANK`, `CASH`, `INVENTORY_GAIN`, `INVENTORY_LOSS`, `OPENING_BALANCE_EQUITY`, plus the equity and fixed-asset roles) are what documents post to — never hard-coded account codes. A company created through the API gets the standard chart with its roles mapped.
- **Business dates** (plan 27, B-005): a ledger fact may not be dated more than **24 hours** in the future (`COMMON.DATE_TOO_FAR_AHEAD`), and — only if the deployment turned it on — not older than the posting window
  (`COMMON.DATE_TOO_FAR_BACK`; opening balances exempt). Orders, purchase orders and recurring drafts may still be dated ahead (not ledger facts). Show the message at the date field; never clamp the date client-side.
- **Tags**: journal *lines* carry `locationId` and `orgUnitId` (nullable); `JournalEntryView` has none. `GET /journal-entries` filters by `locationId`, `orgUnitId`.
- **Manual journal** (`ACCOUNTING.POST`): arbitrary balanced entries, optionally tagged; may not reverse an entry a document owns.
- **Trial balance** must be exactly zero after any complete cycle — the project's strongest invariant.

### 6.5 Cross-cutting API rules the UI must honour
- **Idempotency**: every document write **requires** `Idempotency-Key` (a fresh UUID per *intended* action, reused on a retry of the same action; `COMMON.IDEMPOTENCY_KEY_REQUIRED` otherwise). Master-data creates *accept* it. A refused request does not
  store a response that would block the corrected retry. Same key + different body → `COMMON.IDEMPOTENCY_KEY_CONFLICT`.
- **Concurrency**: master-data `PUT` and `PUT /stock-counts/{id}/lines` require `If-Match` with the ETag from the last GET (428 `COMMON.PRECONDITION_REQUIRED` without; 412 `COMMON.VERSION_CONFLICT` when stale → reload and reapply). Lifecycle transitions are commands (`POST …/confirm`) and cannot apply twice.
- **Pagination**: document lists use cursors (`COMMON.INVALID_CURSOR` if a cursor is tampered with); plain lists are plain arrays.
- **Quantity in the right unit**: lines name a `uomId`; the backend converts to the base unit — see F-010 for the open gap (line views do not yet say which unit their quantities are in).
- **Numbering** is done by the server per organization and document type (`PO-`, `GRN-`, `INV-` supplier invoice, `PMT-`, `DP-`, `SO-`, `DLV-`, `SINV-`, `RCT-`, `TRF-`, `CNT-`); the client never numbers anything.
- **Never fake data** the backend lacks — open a `GAP` thread.

---

## 7. What the frontend must do about access — a checklist

**Do**
1. Rewrite `web/src/domain/access.ts` to scopes `ORGANIZATION | ORG_UNIT | LOCATION`, the container chain of §3.7, and `canAnywhere` unchanged in meaning. Delete `warehouseScope`, `branchScope`, `stockPointScope`, `branchesGranted`.
2. Decide every action from `grants` + the record's own `location` + (for sell/receive/hold) its `capabilities`. Use the flat `permissions` only for menu sections.
3. Hide what would fail; **still handle** 401/403/404/409/412/428/429 on every write with the §3.6 table.
4. Refresh `/me` and the structure lists after any change you cause to roles, assignments, locations or org units, on focus, and after an unexpected 403/404.
5. Generate the permission list in the role editor from the catalog / OpenAPI, not by hand; render unknown capability strings; show the server's own message for `409` capability/in-use errors verbatim.
6. Test every permission-aware screen against the §5 personas (a Playwright script per persona is the right shape) and add a *negative* case: another location's id typed into the URL must show Not found.
7. Show `correlationId` on unexpected errors; branch on `code`, never on `message`.
8. Keep tokens out of browser storage (`web/AGENTS.md`); send `X-Device-Id` on login and refresh.

**Never**
- Decide a button from the flat `permissions` list; treat an empty `grants` as "no access" without checking `superAdmin`.
- Say "you lack permission X" or reveal that a hidden record exists; mention which of 403/404 happened.
- Build a limit, "own records only", field-hiding or approval UI that §3.12 says the server cannot enforce.
- Re-check a capability on an existing document (the server never does).
- Compute money or quantity with `Number()`.

---

## 8. Open items that touch this guide

| Thread | Topic | State |
|---|---|---|
| B-003 | the final location/org-unit contract the web must adopt **once** | OPEN — web has not adopted yet (`access.ts` still has `BRANCH`/`WAREHOUSE`) |
| B-004 / B-005 / B-006 | adjustments post to the ledger; business dates; stock counts | OPEN — map the new error codes |
| F-009 / F-010 / F-011 | find by number; line units; password policy | ACKNOWLEDGED |
| B-007 | read this guide and the [adoption checklist](WEB-ADOPTION-CHECKLIST.md), plan G3, mark G2 superseded | OPEN — opened with this file |

Not planned yet (owner decides): the access-hardening plan implied by §3.12.
