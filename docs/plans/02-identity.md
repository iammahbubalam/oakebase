# Plan 02 — `identity`: workforce identity, RBAC, and the seams for everything after

Status: **awaiting approval** · 2026-08-27 · Phase 1

---

## 0. The one-line summary

> **A new role is a database row. A new module's permissions are one enum file. A new kind of user
> is one interface implementation in the module that owns it. None of them is a change to the
> authorization engine.**

Everything below exists to make those three sentences true. §11 and §12 walk through the ecom and
supplier cases line by line to prove it rather than assert it.

---

## 1. Goal and scope

Staff log in. Every service call checks a permission **and** a scope. `organization`'s 18
currently-open endpoints stop being open.

**In**

- Staff accounts — username and password, JWT with rotating refresh
- Roles, permissions, scoped role assignments
- The `platform/api/security` contracts every other module will use forever
- Privilege-escalation prevention (§8) — the security requirement of this module
- Audit-log writes, deferred from plan 01 because `actor_id` needed users to exist
- Locking down `organization`
- Mandatory test 6: a branch A user cannot reach branch B by direct id

**Out — each absence is a decision, with the trigger that would reverse it**

| Not now | Where it will live | Build it when |
|---|---|---|
| Customer accounts | `ecom` owns them (§11) | the storefront is built |
| Supplier portal | `partner` owns it (§12) | `purchasing` exists — nothing to show before then |
| Custom-role screens | model already stores it; only endpoints missing | an admin needs to create a role |
| Administrative scope — a branch manager who administers *their* branch | extends `RoleAssignmentService` | there is a second administrator |
| Password reset, SSO, MFA, device management | `identity`, later | asked for |
| Job position, employee records | an HR module, or never | there is an HR module |
| Resource rules ("deliveries assigned to *me*") | §13 shows the path | the delivery module asks |
| ABAC / policy engine | — | a rule depends on record attributes, not just scope |
| Role hierarchy / inheritance | **never** | — it creates grants nobody can explain |
| Distributed permission cache | behind `PrincipalResolver` | a profiler names the query |

**Prerequisite — delivered.** Slice A corrected the `organization` model: a warehouse belongs to an
organization, not a branch; branch and warehouse are siblings. That had to settle first, because
scope is defined on top of it.

---

## 2. Three realms, one engine

Three populations will eventually authenticate. They are different problems:

| | Staff | Supplier | Customer |
|---|---|---|---|
| Created by | admin | admin | **self-registration** |
| Population | ~20 | ~50 | **thousands** |
| Credential | username + password | username + password | **phone + OTP** |
| Authorization | roles × scope | owns their statement | owns their orders |
| Compromise costs | the whole business | one supplier's data | one customer's orders |

The industry calls this **Workforce Identity** versus **CIAM** and treats them as separate
disciplines — Keycloak realms, Cognito user pools versus IAM, Okta selling two products. Five of
five decision criteria point the same way here.

**Each realm owns its own accounts table**, in its own module, because those tables have different
columns and different lifecycles. A bug in customer signup must have no code path to the table that
grants `ACCOUNTING.POST`.

**What is shared is mechanics, not users** — hashing, token issue and verify, the servlet filter.
Those live in `platform`, which is what `platform` is for.

### The insight that keeps it one engine

Every principal, whatever its realm, resolves to the same thing: **a set of `(permission, scope)`
grants**.

```
STAFF     →  read role_assignment rows   →  INVENTORY.ADJUST @ WAREHOUSE:abc
                                            BRANCH.READ      @ BRANCH:xyz
PARTNER   →  computed from the account    →  PARTNER_PORTAL.READ  @ PARTNER:{id}
CUSTOMER  →  computed from the account    →  ORDER.READ_OWN       @ CUSTOMER:{id}
```

Staff grants are **stored rows**. Partner and customer grants are **computed** — which is why
50,000 customers produce **zero** rows in `role_assignment`, hold no roles, and need no
administration. Their authorization is a function of who they are.

Business modules see none of it:

```java
authorization.require(Permission.DELIVERY_COMPLETE, ScopeRef.branch(branchId));
```

`sales` never learns that principal types exist.

---

## 3. The contracts — `platform/api/security`

Nine files. **This is the whole extensibility story**; nothing else has to change once these are
right.

```java
public interface Permission {                     // each module's enum implements it
    String code();          // "INVENTORY.ADJUST"
    String module();        // "INVENTORY"
    String description();   // shown to an admin picking permissions for a role
}

public interface PermissionCatalog {              // one @Bean per module
    Collection<? extends Permission> permissions();
}

public enum ScopeType { ORGANIZATION, BRANCH, WAREHOUSE }   // + PARTNER, CUSTOMER later

public record ScopeRef(ScopeType type, UUID id) {
    public static ScopeRef organization(UUID id) { ... }
    public static ScopeRef branch(UUID id)       { ... }
    public static ScopeRef warehouse(UUID id)    { ... }
}

public interface ScopeHierarchy {                 // implemented by the module owning the scope
    Set<ScopeType> handles();
    List<ScopeRef> ancestorsOf(ScopeRef scope);
}

public enum PrincipalType { STAFF, CUSTOMER, PARTNER }

public record Grant(String permissionCode, ScopeRef scope) { }

public record CurrentUser(UUID id, PrincipalType type, String displayName,
                          boolean superAdmin, Set<Grant> grants) { }

public interface PrincipalResolver {              // implemented by the module owning the realm
    PrincipalType type();
    Optional<CurrentUser> resolve(UUID principalId);
}

public interface AuthorizationService {
    void require(Permission permission, ScopeRef scope);   // throws; never returns false
    boolean has(Permission permission, ScopeRef scope);    // for conditional read paths
    CurrentUser current();
}
```

### Three deliberate choices

**There is no `require(permission)` overload.** A permission check without a scope check is how a
Dhaka user reads Chittagong's data. Removing the overload makes the unsafe call *impossible to
write*, not merely discouraged. This is the single most important line in the plan.

**`require` throws rather than returning a boolean.** A forgotten `if` around a boolean is a silent
bypass; a forgotten `require` is a missing line that review and tests catch.

**`Permission` is an interface, not one central enum.** A module declares its own capabilities and
`identity` never imports it — the boundary test fails the build if it tries. Same pattern as
`ErrorCode`, already proven here.

---

## 4. Permissions

`MODULE.ACTION`. A capability, never a job title.

```java
public enum IdentityPermission implements Permission {
    USER_READ   ("IDENTITY.USER_READ",   "View staff accounts."),
    USER_MANAGE ("IDENTITY.USER_MANAGE", "Create, edit and disable staff accounts."),
    ROLE_READ   ("IDENTITY.ROLE_READ",   "View roles and their permissions."),
    ROLE_MANAGE ("IDENTITY.ROLE_MANAGE", "Create and edit roles. Distinct from assigning them."),
    ROLE_ASSIGN ("IDENTITY.ROLE_ASSIGN", "Grant an existing role to a user within a scope.");
    ...
}

@Bean PermissionCatalog identityPermissions() { return () -> List.of(IdentityPermission.values()); }
```

`identity` collects every catalog bean on startup and syncs the union into `identity.permission`.

**Why a table when the enum is truth:** the custom-role screen needs something to list, and
`role_permission` needs something to reference. Codes that vanish from an enum are marked
**stale, never deleted** — deleting one would silently strip it from every role holding it.

**V1 set:** the five above plus `ORGANIZATION.READ/MANAGE`, `BRANCH.READ/MANAGE`,
`WAREHOUSE.READ/MANAGE`. Eleven codes. Every later module adds its own and changes nothing here.

---

## 5. Roles

A named set of permissions. Data, not code.

```
role
  id · code (immutable) · name · description
  system  boolean     -- seeded: assignable, never editable or deletable
  status              -- ACTIVE | ARCHIVED
```

**No hierarchy, no inheritance.** Composition instead: a supervisor role lists the operator's
permissions plus its own. Inheritance produces "why can this user do that" incidents and is the
first thing that makes an RBAC system unexplainable.

`system = true` matters: without it `SUPER_ADMIN` is one careless `UPDATE` from harmless.

| V1 role | Typical scope | Purpose |
|---|---|---|
| `SUPER_ADMIN` | ORGANIZATION | everything; bypasses checks (§9) |
| `BRANCH_MANAGER` | BRANCH | runs one branch |
| `WAREHOUSE_MANAGER` | WAREHOUSE | stock operations |
| `DELIVERY_MAN` | BRANCH | delivery read and status update |

Accountant, cashier, packaging supervisor, "night shift operator" — **rows, later, no code.**

---

## 6. Scope

```
ORGANIZATION:O  →  O, every branch of O, every warehouse of O
BRANCH:B        →  B
WAREHOUSE:W     →  W
```

Branch and warehouse are siblings (slice A), so neither contains the other. Reaching a warehouse
needs an explicit warehouse grant or organization scope — stricter than inferring access from a
hierarchy, and it falls out of the model rather than needing a rule.

`identity` answers *"is W inside ORGANIZATION:O?"* without owning the org tree: `organization`
implements `ScopeHierarchy`, and in V1 that implementation is a few lines, because every scope's
only ancestor is its organization. Resolved **once per request**, not per check.

---

## 7. Assignment

```
role_assignment
  id · account_id · role_id · scope_type · scope_id
  granted_by · granted_at
  UNIQUE (account_id, role_id, scope_type, scope_id)
```

*Rahim has Warehouse Manager at Warehouse A.* Several assignments per user; effective permissions
are the **union**. No precedence, no negative grants — an authorization decision should be boring.

`scope_id` is a plain `uuid` with **no foreign key** to `organization.branch`. Cross-schema FKs are
forbidden (spec §7.1); validity is a service check through `ScopeHierarchy`.

---

## 8. Privilege escalation — the security requirement of this module

Without explicit rules this works:

```
holds ROLE_ASSIGN → creates a role containing every permission → assigns it to self → super admin
```

Four rules, each enforced in a service, each with a test:

**R1 — managing and assigning are different permissions.** `ROLE_MANAGE` creates and edits;
`ROLE_ASSIGN` grants existing roles. A branch manager gets the second, never the first.

**R2 — you cannot grant a permission you do not hold.** *(subset rule)* Creating or editing a role,
the resulting permission set must be a subset of the actor's own effective permissions. This closes
"create a god role" — you cannot put in what you do not have.

**R3 — you cannot assign a role to yourself.** Closes self-escalation even where R2 permits the
role to exist.

**R4 — system roles are immutable, and only `SUPER_ADMIN` may grant `IDENTITY.*`.** Stops an
administrator building a role that hands out administration.

**Not closed:** two administrators colluding — A grants B, B grants A. Detectable in the audit log,
not preventable without approval workflows. Stated rather than hidden.

---

## 9. `SUPER_ADMIN`

Bypasses permission checks. Does **not** bypass the audit log.

The authority-and-privacy split: total operational control, and the audit log readable **only** by
`SUPER_ADMIN` — staff cannot see what the owner changed, while the record still exists for the
owner, an auditor, and any future dispute.

Implemented as an explicit early return in `AuthorizationService`, **not** as a role holding every
permission — otherwise a new module's permissions would silently not apply to the owner until
someone remembered to add them.

---

## 10. Authentication

Username and password. No email, no phone — warehouse and delivery staff may have neither, and an
administrator creates every account.

| | |
|---|---|
| Hashing | BCrypt cost 12 |
| Access token | JWT, 15 minutes; claims `sub`, `typ`, `exp`; header carries `kid` |
| Refresh token | opaque, **hashed at rest**, rotating, **30 days** |
| Reuse detection | presenting an already-rotated token revokes the **whole family** |
| Revocation triggers | logout · password change · account disabled · admin revokes sessions |
| Device binding | refresh token bound to a hashed device id; mismatch revokes the family |
| Signing | **RS256**, RSA-2048. Private key from `JWT_PRIVATE_KEY`; **absent means refuse to start** (rule 14) |
| Lockout | 5 failures → 15 minutes |
| Disabled user | denied on the **next request** |

### Why RS256 and not HMAC — a deviation from the approved plan

This plan originally specified a shared `JWT_SECRET`, which means HS256: one secret that both signs
and verifies. **Changed to RS256 (RSA-2048) at the human's direction, 2026-09-01.** Recorded here
because rule 5 says a departure from the plan is raised before it is built, not explained after.

With HMAC, the ability to verify a token *is* the ability to mint one — they are the same secret.
That is fine while exactly one process ever sees a token, which is true today. It stops being true
the moment the online store integrates with this system: a storefront, or an edge proxy doing
request filtering, needs to check that a token is genuine without gaining the power to issue one for
any user it likes. RS256 splits those two capabilities; HS256 cannot.

The cost is real but small: signing is roughly two orders of magnitude slower than HMAC — still well
under a millisecond, and it happens once per login and once per refresh, never per request. Tokens
grow by a few hundred bytes.

**The decisive argument is timing, not cryptography.** Switching later is not a config change: every
token in circulation becomes unverifiable, so every session breaks at the moment of deploy, and the
`kid` header has to be introduced anyway. Doing it now costs an afternoon. Doing it in a year costs
a forced logout of every user in the field.

Ed25519 would be smaller and faster than RSA on every axis. RSA was chosen for breadth of tooling
support — an integration partner's HTTP library will support RS256 without argument.

### Key handling — three rules, each closing a failure class

**1. The application never generates a key.** Not in dev, not on first boot, not ever. Generation
lives in `make jwt-keygen`, which shells out to `openssl` and prints a PKCS#8 PEM to paste into
`.env`. The tempting alternative — auto-generate in dev, require the env var in production — needs a
profile check to separate them, and a wrong profile check means production quietly signs with a
self-generated key that changes on every restart. Every session dies at each deploy, and nothing
reports an error. With no generation code there is no check to get wrong.

**2. The key is read from `JWT_PRIVATE_KEY`, and its absence stops startup in every profile.** No
default, no fallback, no "dev only" branch — rule 14, and the previous codebase's `CRIT-3`. Tests
build a throwaway keypair in-process, so the test suite needs no environment and no key on disk.

**3. Every token header carries `kid`.** Nothing rotates keys in V1. The header is present anyway
because adding it later changes the token format, and a verifier that has cached a keyless JWKS
entry has no way to pick between two keys during a rotation. One field now; a rotation becomes
possible without a flag day.

### The public key is published

`GET /.well-known/jwks.json` — unauthenticated, public key only, no private material, standard JWKS
shape so any library consumes it without custom code.

This endpoint is the entire reason RS256 is worth its cost. Without it nothing else can verify, and
asymmetric signing is strictly worse than HMAC: slower, larger, more to manage, no benefit. It is
about thirty lines, and it is what makes the storefront integration a configuration line rather than
a shared secret handed between two systems.

Publishing a public key is not a disclosure. It verifies signatures and cannot produce them, which
is the property being bought.

**Revocation is immediate** because grants are resolved from the database every request, and that
resolution checks `account.status`. A dismissed employee loses access at once rather than whenever
their token expires. Cost: one indexed query per request — correct at this volume, cacheable behind
`PrincipalResolver` later without touching the domain.

### Why 30 days is the right number, and what it costs

Warehouse and delivery staff work from phones in the field. A 7-day refresh means re-logging in
every week, which in practice means a shared password written on a wall. Thirty days is the
industry norm for this kind of client.

Long life is only safe because of three mechanisms, none optional:

**1. Rotation.** Every refresh issues a new token and revokes the one presented. A refresh token is
single-use, so the window in which any one value is valid is minutes, not thirty days.

**2. Reuse detection.** If an already-rotated token is presented, the *entire family* is revoked
and the user must log in again. There is only one way that happens: someone kept a copy. This is
what turns theft from thirty days of quiet access into one failed request and a forced re-login.

**3. Server-side revocation.** Four triggers, and the last two are why 30 days is defensible:

| Trigger | Effect |
|---|---|
| Logout | revoke this token |
| **Password change** | revoke **every** token for the account |
| Account disabled | resolution already fails; tokens revoked too |
| **`SUPER_ADMIN` revokes sessions** | revoke every token for a chosen account |

The last one is the new requirement 30 days creates. A lost or stolen phone is otherwise thirty
days of access with nothing you can do about it. `POST /users/{id}/revoke-sessions` — permissioned,
audited — is the answer, and it belongs in slice E rather than being discovered later.

The refresh token is stored as a **hash**: a leaked database dump must not be a set of working
sessions.

### Device binding

Every refresh token is bound to the device that obtained it.

The client generates a device id once — a UUID kept in Keychain, Keystore or `localStorage` — and
sends it as `X-Device-Id` on login and on every refresh. The server stores **SHA-256 of that id**
alongside the token, never the id itself. On refresh the hash is recomputed and compared:

```
match     → rotate, issue the next token
mismatch  → revoke the entire family, 401, audit an event
```

**What this genuinely buys — three things:**

1. **A token that leaks off the device is inert.** Exfiltrated over the network, scraped from a
   log, lifted from a database backup — none of it works from another machine.
2. **A theft signal that pairs with reuse detection.** Same token family, different device, is not
   something a legitimate client ever does. Revoking the family on mismatch turns a stolen token
   into one failed request.
3. **Per-device session management.** `GET /me/sessions` lists "Samsung A12 · last used 2h ago ·
   Dhaka"; `DELETE /me/sessions/{id}` ends one. A staff member who loses a phone can cut it off
   without an administrator, and `SUPER_ADMIN` can do it for them.

**What it does not buy, stated plainly:** an attacker who has the *device* has the device id too,
so this stops token *transfer*, not device compromise. Real cryptographic device binding needs
DPoP (RFC 9449) or mTLS, where the client proves possession of a private key it cannot export.
That is the upgrade path if it is ever warranted; it is not V1, and pretending a hashed identifier
is equivalent would be worse than not having it.

**Why the device id is hashed** even though it is not a secret: `refresh_token` rows are the most
attractive table in the database, and a dump should yield neither a working token nor a usable
device identifier. Hashing both costs nothing.

**A device label** (`"Samsung A12"`, derived from the User-Agent) is stored for the session list.
It is **display only** and never part of an authorization decision — a User-Agent is caller-supplied
and trivially forged.

**The access token stays at 15 minutes** and is deliberately not extended to match. It carries no
revocation of its own — nothing can call it back once issued — so its lifetime *is* its blast
radius. A disabled employee is denied on the next request because grants resolve from the database
every time; that guarantee is worth far more than saving a refresh round-trip every quarter hour.

---

## 11. How `ecom` is added later — the walkthrough

This is the test of the whole design.

### What `ecom` writes

```
ecom/
├── api/
│   ├── query/CustomerQuery.java
│   ├── view/CustomerView.java
│   └── type/EcomPermission.java          ORDER.READ_OWN · ORDER.PLACE · SUBSCRIPTION.MANAGE_OWN
└── internal/
    ├── domain/CustomerAccount.java       phone · otp_hash · verified_at · status
    ├── persistence/CustomerAccountRepository.java
    ├── service/
    │   ├── CustomerRegistrationService.java     self-registration, OTP
    │   └── CustomerPrincipalResolver.java       ← implements PrincipalResolver
    └── web/CustomerAuthController.java          /api/v1/shop/auth/*
```

Plus `V9__ecom.sql` creating `ecom.customer_account` — **its own schema, its own table.**

### The resolver, in full

```java
@Component
class CustomerPrincipalResolver implements PrincipalResolver {

    @Override public PrincipalType type() { return PrincipalType.CUSTOMER; }

    @Override
    public Optional<CurrentUser> resolve(UUID customerId) {
        return accounts.findActiveById(customerId).map(account -> new CurrentUser(
                account.getId(), PrincipalType.CUSTOMER, account.getDisplayName(),
                false,                                     // never a super admin
                // Computed, not stored. No role rows, no assignments, nothing to administer.
                Set.of(new Grant("ORDER.READ_OWN",          ScopeRef.customer(account.getId())),
                       new Grant("ORDER.PLACE",             ScopeRef.customer(account.getId())),
                       new Grant("SUBSCRIPTION.MANAGE_OWN", ScopeRef.customer(account.getId())))));
    }
}
```

### And the scope

```java
@Component
class CustomerScopeHierarchy implements ScopeHierarchy {
    @Override public Set<ScopeType> handles()               { return Set.of(ScopeType.CUSTOMER); }
    @Override public List<ScopeRef> ancestorsOf(ScopeRef s) { return List.of(); }  // owns only itself
}
```

### What changes elsewhere

| | |
|---|---|
| `identity` | **nothing** |
| `AuthorizationService` | **nothing** |
| `JwtAuthenticationFilter` | **nothing** — it already dispatches on `typ` |
| `sales`, `inventory`, `accounting` | **nothing** |
| `platform.api.security.ScopeType` | one constant: `CUSTOMER` |
| Migrations to existing tables | **none** |

**One enum constant.** That is the whole cost of a new realm, and it is only that because
`PrincipalResolver` and `ScopeHierarchy` exist from day one.

A customer hitting `GET /api/v1/shop/orders/{id}` runs the same check any staff request does:

```java
authorization.require(EcomPermission.ORDER_READ_OWN, ScopeRef.customer(order.customerId()));
```

Another customer's order carries a different `customerId`, so no grant matches → **404**. Not a
special case; the ordinary path.

---

## 12. How the supplier portal is added later

Same shape, smaller. `partner` owns it, because `partner` owns the concept of a supplier.

```
partner/internal/
├── domain/PartnerAccount.java              username · password_hash · partner_id
├── service/PartnerPrincipalResolver.java   → PrincipalType.PARTNER
└── service/PartnerScopeHierarchy.java      → ScopeType.PARTNER
```

```java
Set.of(new Grant("PARTNER_PORTAL.READ_STATEMENT", ScopeRef.partner(account.partnerId())),
       new Grant("PARTNER_PORTAL.READ_ORDERS",    ScopeRef.partner(account.partnerId())))
```

`purchasing` and `accounting` then expose read endpoints checking
`require(PARTNER_PORTAL_READ_STATEMENT, ScopeRef.partner(id))`. A supplier reading another
supplier's statement has no matching grant — **the worst bug this system could have, prevented by
the absence of a `require(permission)` overload rather than by a check someone might forget.**

**Sequencing:** not before `purchasing` and `accounting` exist. Until then there are no purchase
orders and no payments — literally nothing to show.

---

## 13. Extensibility, scenario by scenario

| Scenario | Java | Migration | Engine | Frontend |
|---|---|---|---|---|
| New role `DELIVERY_SUPERVISOR` | — | — | — | — |
| New role from existing permissions | — | — | — | — |
| **New module** `ROUTE_MANAGEMENT` | its own enum + one `@Bean` | — | — | — |
| **Custom roles from a UI** | endpoints only | — | — | screens |
| **New scope** `DELIVERY_ZONE` | 1 constant + 1 `ScopeHierarchy` | — | — | — |
| **New realm** (ecom, partner) | 1 constant + 1 `PrincipalResolver` | its own tables | — | — |
| Frontend by capability | — | — | — | reads `/me` |
| **Resource-level** ("assigned to me") | a `ScopeType.ASSIGNMENT`, or a service predicate | — | — | — |
| **Extract to a service** | `PrincipalResolver` becomes an HTTP client | — | — | — |

The row that matters most is **new module**: `inventory` adds `InventoryPermission` and a bean.
`identity` does not change and *cannot even see* the enum — the boundary test forbids the import.

---

## 14. Authorization flow

```mermaid
sequenceDiagram
    participant C as Client
    participant F as JwtAuthenticationFilter (platform)
    participant R as PrincipalResolver (identity / ecom / partner)
    participant S as Any service
    participant A as AuthorizationService (identity)
    participant H as ScopeHierarchy (organization / …)

    C->>F: request + Bearer token
    F->>F: verify signature and expiry; read `typ`
    F->>R: resolve(principalId)              (dispatched by type)
    R->>R: account ACTIVE? else empty → 401
    R->>R: grants — read for STAFF, computed for CUSTOMER/PARTNER
    R-->>F: CurrentUser
    F->>F: place in SecurityContext

    S->>A: require(INVENTORY_ADJUST, warehouse(W))
    A->>A: superAdmin? → allow
    A->>H: ancestorsOf(warehouse(W))
    H-->>A: [organization(O)]
    A->>A: any grant matches W or O?
    alt matched
        A-->>S: return, proceed
    else
        A-->>S: DomainException → 403, or 404 on a scoped read
    end
```

**Default deny at every step.** Unknown permission, unknown scope, missing assignment, disabled
account, unresolvable hierarchy, unknown principal type — each produces deny. No path turns absent
information into allow.

---

## 15. Schema — `V5__identity.sql`

```
identity.account
  id · username (unique, immutable) · password_hash · display_name
  status  ACTIVE | DISABLED | LOCKED
  failed_attempts · locked_until · last_login_at
  created_at/by · updated_at/by · version

identity.role
  id · code (unique, immutable) · name · description
  system boolean · status · audit · version

identity.permission                     -- synced from PermissionCatalog beans at startup
  code PK · module · description · stale boolean

identity.role_permission
  role_id → role · permission_code → permission
  PRIMARY KEY (role_id, permission_code)

identity.role_assignment
  id · account_id → account · role_id → role
  scope_type · scope_id · granted_by · granted_at
  UNIQUE (account_id, role_id, scope_type, scope_id)

identity.refresh_token
  id · account_id → account · token_hash (unique)
  device_id_hash  varchar(64) NOT NULL     -- SHA-256 of the client's X-Device-Id
  device_label    varchar(100)             -- display only, never authorization
  ip_first_seen · ip_last_seen · last_used_at
  issued_at · expires_at · revoked_at · replaced_by
  family_id                                -- rotation chain; revoked as a unit on reuse or
                                           -- device mismatch
```

Indexes: `role_assignment(account_id)` — read on **every request**, the hot path ·
`role_permission(role_id)` · `refresh_token(account_id, revoked_at)` · `refresh_token(family_id)`.

`V6__seed_identity.sql`: the `SUPER_ADMIN` role, the four V1 roles, and the first account with its
password from `OAKEBASE_ADMIN_PASSWORD`. **Refuses to start in production if absent.**

---

## 16. Spring Security wiring

```
platform/internal/security/
├── SecurityConfig.java              stateless · CSRF off · deny by default
├── JwtAuthenticationFilter.java     token → PrincipalResolver → SecurityContext
├── TokenIssuer.java                 sign · verify · rotate  (RS256)
├── SigningKeys.java                 reads JWT_PRIVATE_KEY; refuses to start without it
├── JwksController.java              GET /.well-known/jwks.json — public key only
└── PasswordHasher.java              BCrypt

identity/internal/service/
└── AuthorizationServiceImpl.java    the decision
```

**No `@PreAuthorize` anywhere.** Method security on controllers silently exempts scheduled jobs,
event handlers and import routines — none of which arrive through a filter chain. The check lives
in the application service, the one place every caller passes through.

`SecurityConfig` permits only `/api/v1/auth/**`, `/.well-known/jwks.json` and
`/actuator/health`; everything else requires
authentication, and *authorization* is then the service's job.

---

## 17. Risks

| # | Risk | Severity | Control |
|---|---|---|---|
| R-1 | Privilege escalation | **Critical** | §8 — four rules, four tests |
| R-2 | A scope check forgotten at a call site | **Critical** | no `require(permission)` overload exists |
| R-3 | Bootstrap leaves a default password reachable | High | env var; refuses to start without it |
| R-4 | Disabled user keeps working until token expiry | Medium | status checked in per-request resolution |
| R-4b | **Lost or stolen phone = 30 days of access** | Medium | rotation · reuse detection · device binding · self-service and admin session revocation (§10) |
| R-4c | Refresh token exfiltrated from a log, backup or the network | Medium | device binding makes it unusable elsewhere; token and device id both stored hashed |
| R-5 | Cross-realm confusion — a customer id resolving as staff | Medium | `typ` claim, separate tables, a resolver handles only its own type |
| R-6 | Authorization becomes a per-request cost problem | Low | one indexed query; cache behind the resolver if profiled |
| R-7 | Over-engineering — several systems described are not V1 | Medium | §1 out-of-scope table, each with a trigger |

---

## 18. Security review

| Threat | Control |
|---|---|
| Privilege escalation | §8 |
| Self-escalation | R3 — cannot assign to self |
| Cross-branch access | mandatory scope + test 6 |
| Cross-organization access | organization is the outermost scope |
| Cross-customer / cross-supplier read | no matching grant → 404 |
| IDOR | out-of-scope entities return **404, not 403** — a 403 confirms the row exists |
| Disabled user | checked per request |
| Stolen refresh token | hashed at rest · rotated · reuse revokes the family · **bound to a device**, so it is inert elsewhere |
| Device compromise | **not covered** — the device id travels with the device. DPoP or mTLS is the upgrade path (§10). |
| Brute force | lockout after 5 failures |
| Weak or missing secret | refuse to start |
| Admin abuse | audit log, `SUPER_ADMIN`-readable only |
| Direct database access | out of scope by design — the owner has `psql` |

---

## 19. Assumptions

| # | |
|---|---|
| A1 | Organization is a **scope**, not a tenant. No `tenant_id`, no RLS. |
| A2 | A staff account belongs to one organization. |
| A3 | Staff accounts are created by an administrator; no self-registration in `identity`. |
| A4 | Scope cascades downward only; branch and warehouse are siblings. |
| A5 | Permissions are enums, synced to a table so a UI can list them. |
| A6 | Several concurrent sessions per user are allowed, one per device, each independently revocable. No cap in V1. |
| A7 | `SUPER_ADMIN` bypasses checks, never the audit log. |
| A8 | Job position is not modelled. |

---

## 20. Implementation slices

| # | Slice | Exit criterion |
|---|---|---|
| ~~A~~ | ~~Warehouse under organization~~ | **done** — 139 tests green |
| **B** | `platform/api/security` — the nine contracts, no implementation | compiles; boundary test green |
| **C** | `organization` implements `ScopeHierarchy` | cascade tests: org covers both, branch and warehouse cover only themselves |
| **D** | `V5` schema, aggregates, permission sync | startup populates `identity.permission`; vanished codes flagged, not deleted |
| **E1** | Signing keys, `TokenIssuer` (RS256 + `kid`), JWKS endpoint, BCrypt, login | refuses to start without `JWT_PRIVATE_KEY`; a token verifies against the published JWKS and against nothing else |
| **E2** | 30-day rotating refresh bound to a device, lockout, session management | login · refresh · **reuse detection revokes the family** · **device mismatch revokes the family** · password change revokes all · `GET/DELETE /me/sessions` · admin revoke-sessions |
| **F** | `AuthorizationServiceImpl` + `IdentityPrincipalResolver` + filter | grant resolution, cascade, disabled-user-denied-immediately |
| **G** | Role and assignment services | **the four escalation tests** — the security core |
| **H** | Endpoints — `/auth/login`, `/auth/refresh`, `/me`, users, roles, assignments | `/me` returns effective permissions for the frontend |
| **I** | Lock down `organization` — `require(...)` in every service method | **test 6**; every existing IT authenticates first |
| **J** | Audit writes + `V6` seed | password from env; refuses to start in prod without it |

Slice G is where the module earns its keep. Slice I is where the open endpoints close.

**Estimate: 3–4 days.**

Every slice ends with a **mutation sweep** over what it added — a green suite proves the code runs,
not that the tests check anything. That discipline already found three unprotected rules in `Money`
and `Quantity`.

---

## 21. ADRs

| # | Decision | Alternative rejected | Trade-off accepted |
|---|---|---|---|
| 1 | `identity` is workforce-only; each realm owns its accounts | one table with a `type` column (Odoo's model) | a person who is both staff and customer has two accounts |
| 2 | Grants computed for customer/partner, stored for staff | role rows for every customer | two code paths in resolution |
| 3 | `Permission` interface + per-module enums + catalog beans | one central enum | a startup sync step |
| 4 | Permissions referenced by code string, not ordinal | enum ordinal | needs the stale check |
| 5 | Roles are data; no hierarchy | inheritance | deep role trees flattened by hand |
| 6 | `ScopeRef` value object | `"warehouse:123"` strings | marginally more code |
| 7 | `ScopeHierarchy` implemented by scope-owning modules | `identity` importing every module | one interface, one impl in V1 |
| 8 | Grants resolved per request from the database | a cache | one indexed query per request |
| 9 | `SUPER_ADMIN` bypasses rather than holding every permission | a role with everything | must be excluded from grant logic explicitly |
| 10 | **Scope is a required argument** | a convenience overload | no convenience overload |
| 11 | Checks in the application service, not `@PreAuthorize` | method security on controllers | slightly more verbose |
| 12 | `scope_id` has no cross-schema FK | a real foreign key | validity is a service check |
| 13 | 30-day refresh, bound to a hashed device id, rotating with reuse detection | 7 days; or no device binding | field staff cannot re-login weekly; binding stops token transfer but not device compromise |
| 14 | Device id supplied by the client, stored hashed | server-derived fingerprinting (UA, IP) | fingerprints break on browser and network changes, locking out legitimate users |
| 15 | **RS256 (RSA-2048), not HS256** | a shared `JWT_SECRET` | slower signing and larger tokens, in exchange for verification that cannot mint — required the moment the storefront integrates |
| 16 | **The application never generates a signing key** | auto-generate in dev, require it in prod | one manual `make jwt-keygen` step, in exchange for removing the profile check whose failure silently weakens production |
| 17 | **`kid` in every token from day one** | add it when rotation is first needed | one unused header field, in exchange for rotation never needing a flag day |
| 18 | **JWKS published at `/.well-known/jwks.json`** | keep verification internal until a second verifier exists | one public endpoint now; without it RS256 is strictly worse than HMAC |

---

## 22. Open questions

| # | Question | Default if unanswered |
|---|---|---|
| 1 | May a `BRANCH_MANAGER` create users in their own branch? | No — administrative scope is deferred |
| 2 | Lockout after 5 failures for 15 minutes? | Yes |
| 3 | 15-minute access token — too short for staff on poor connectivity? | 15 minutes with silent refresh |
| 4 | Password rules? | 10 characters minimum, no composition rules — length beats symbols |
| 5 | Cap concurrent devices per user? | No cap in V1; add one if session lists start showing forgotten devices |

---

**Approve, change, or reject.** No code until you say.
