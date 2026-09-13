-- Workforce identity: staff accounts, roles, permissions, scoped assignments, sessions.
--
-- Staff only. A future customer/supplier self-service portal (docs/BACKLOG.md) will need its own
-- login table, owning its own accounts — different columns, different lifecycle, and a bug in that
-- sign-up must have no code path to the table that grants ACCOUNTING.POST. Plan 02 §2. (This
-- comment named `ecom`/`partner` as the future schemas before the master-data side was actually
-- built as `customer`/`supplier`; corrected 2026-09-08 rather than asserting a schema that was
-- never designed — see the portal backlog entry for the real shape that would take.)

-- ---------------------------------------------------------------- account

CREATE TABLE identity.account
(
    id              uuid PRIMARY KEY     DEFAULT uuidv7(),
    -- Set at creation from the creating administrator's scope, never updated: moving an account
    -- between organizations would rewrite who its past audit entries were attributable to. A
    -- person working for two organizations holds two accounts — separate credentials, so a
    -- compromised password reaches one organization, not both. Plain uuid, no foreign key: the
    -- reference crosses a module boundary (spec §7.1).
    organization_id uuid         NOT NULL,
    -- Immutable. It appears in audit entries; changing it would rewrite who did what.
    username        varchar(50)  NOT NULL,
    password_hash   varchar(100) NOT NULL,
    display_name    varchar(200) NOT NULL,
    status          varchar(20)  NOT NULL DEFAULT 'ACTIVE',

    -- Lockout state. Kept on the account rather than in a cache so it survives a restart —
    -- otherwise a redeploy resets every attacker's counter.
    failed_attempts smallint     NOT NULL DEFAULT 0,
    locked_until    timestamptz,
    last_login_at   timestamptz,

    created_at      timestamptz  NOT NULL DEFAULT now(),
    created_by      uuid,
    updated_at      timestamptz  NOT NULL DEFAULT now(),
    updated_by      uuid,
    version         bigint       NOT NULL DEFAULT 0,

    CONSTRAINT account_username_unique UNIQUE (username),
    CONSTRAINT account_status_valid CHECK (status IN ('ACTIVE', 'DISABLED', 'LOCKED')),
    CONSTRAINT account_failed_attempts_sane CHECK (failed_attempts >= 0)
);

-- Read on every administrative check, and it is the column that decides whether a caller may act
-- on a row at all.
CREATE INDEX account_organization_idx ON identity.account (organization_id);

COMMENT ON COLUMN identity.account.password_hash IS
    'BCrypt. Never a raw password, never a reversible encoding.';
COMMENT ON TABLE identity.account IS
    'Staff. Each account belongs to exactly one organization (organization_id, immutable). Role '
        'assignments then say what it may do and where inside that organization — an account with '
        'no assignment can sign in and do nothing.';

-- ---------------------------------------------------------------- role

CREATE TABLE identity.role
(
    id              uuid PRIMARY KEY     DEFAULT uuidv7(),
    -- The organization this role was defined for and may be assigned within, or NULL for a
    -- platform-wide role. A role definition carries the scope it was defined at — the shape GCP
    -- IAM custom roles and Kubernetes' Role vs ClusterRole already use — and may be assigned at
    -- that scope or narrower, never elsewhere. SUPER_ADMIN is the one row that stays NULL, because
    -- that is what it already is, not because it is special-cased.
    organization_id uuid,
    code            varchar(50)  NOT NULL,
    name            varchar(100) NOT NULL,
    description     varchar(500),
    -- Seeded roles: assignable, never editable or deletable. Without this, SUPER_ADMIN is one
    -- careless UPDATE away from harmless.
    system_role     boolean      NOT NULL DEFAULT false,
    status          varchar(20)  NOT NULL DEFAULT 'ACTIVE',

    created_at      timestamptz  NOT NULL DEFAULT now(),
    created_by      uuid,
    updated_at      timestamptz  NOT NULL DEFAULT now(),
    updated_by      uuid,
    version         bigint       NOT NULL DEFAULT 0,

    CONSTRAINT role_status_valid CHECK (status IN ('ACTIVE', 'ARCHIVED')),
    -- Platform-wide and system-seeded coincide exactly today. If that ever needs to diverge (a
    -- platform-wide role that is not seeded, or a seeded org-scoped template) it is a new,
    -- deliberate migration, not a constraint loosened now for a need that does not exist yet.
    CONSTRAINT role_organization_matches_system_flag
        CHECK ((organization_id IS NULL) = system_role),
    -- CRITICAL FIX: an organization admin could once create an org-scoped role whose *code* was
    -- the literal string "SUPER_ADMIN" (the two partial unique indexes below only enforce
    -- uniqueness within each half, not across them) and hand it to an accomplice. PrincipalLookup
    -- matched the bypass on this code string alone, so that accomplice became a genuine platform
    -- super admin. The application-level fix is in PrincipalLookup (also require isSystemRole()
    -- and ACTIVE status); this is the belt to that braces — the code "SUPER_ADMIN" can only ever
    -- belong to a system role, full stop, enforced even against a bug that bypasses the service.
    CONSTRAINT role_super_admin_code_is_system_only
        CHECK (code <> 'SUPER_ADMIN' OR system_role = true)
);

-- Two partial indexes, not one global UNIQUE(code): a code is unique among platform-wide roles,
-- and separately unique per organization — "CASHIER" in org A and "CASHIER" in org B are different
-- roles that happen to share a name, not a collision.
CREATE UNIQUE INDEX role_code_unique_platform
    ON identity.role (code) WHERE organization_id IS NULL;
CREATE UNIQUE INDEX role_code_unique_org
    ON identity.role (organization_id, code) WHERE organization_id IS NOT NULL;

-- The hot lookup: every RoleService method filters or validates by organization.
CREATE INDEX role_organization_idx ON identity.role (organization_id);

COMMENT ON TABLE identity.role IS
    'system_role = true means assignable but never editable, archivable or deletable, and '
        'organization_id is NULL — platform-wide. Without it SUPER_ADMIN is one careless UPDATE '
        'away from harmless.';

-- ---------------------------------------------------------------- permission
--
-- The enum in each module is the source of truth; this table is the queryable projection, so an
-- administrator can be shown a list and a role has something to reference.
--
-- Rows are never deleted. A code that disappears from an enum is marked stale — deleting it would
-- silently strip the permission from every role holding it, with nothing to say so.

CREATE TABLE identity.permission
(
    code        varchar(100) PRIMARY KEY,
    module      varchar(50)  NOT NULL,
    description varchar(500) NOT NULL,
    stale       boolean      NOT NULL DEFAULT false,
    synced_at   timestamptz  NOT NULL DEFAULT now(),

    CONSTRAINT permission_code_shape CHECK (code ~ '^[A-Z][A-Z0-9_]*\.[A-Z][A-Z0-9_]*$')
);

CREATE INDEX permission_module_idx ON identity.permission (module) WHERE NOT stale;

-- ---------------------------------------------------------------- role → permissions

CREATE TABLE identity.role_permission
(
    role_id         uuid         NOT NULL,
    permission_code varchar(100) NOT NULL,

    CONSTRAINT role_permission_pk PRIMARY KEY (role_id, permission_code),
    CONSTRAINT role_permission_role_fk FOREIGN KEY (role_id)
        REFERENCES identity.role (id) ON DELETE CASCADE,
    -- No cascade: a permission row is never deleted, only marked stale. If this ever fired it
    -- would mean the sync deleted something, which is exactly what must not happen.
    CONSTRAINT role_permission_permission_fk FOREIGN KEY (permission_code)
        REFERENCES identity.permission (code)
);

-- ---------------------------------------------------------------- assignment

CREATE TABLE identity.role_assignment
(
    id         uuid PRIMARY KEY    DEFAULT uuidv7(),
    account_id uuid        NOT NULL,
    role_id    uuid        NOT NULL,

    -- Mirrors platform.api.security.ScopeType. A new scope type needs this CHECK widened; the
    -- constraint is deliberate, so an unknown scope cannot be stored and later silently match.
    scope_type varchar(20) NOT NULL,
    -- Plain uuid, no foreign key. It points into another module's schema, and a cross-schema FK
    -- is exactly what the module boundaries forbid (spec §7.1). Validity is a service check.
    scope_id   uuid        NOT NULL,

    granted_by uuid,
    granted_at timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT role_assignment_account_fk FOREIGN KEY (account_id)
        REFERENCES identity.account (id) ON DELETE CASCADE,
    CONSTRAINT role_assignment_role_fk FOREIGN KEY (role_id)
        REFERENCES identity.role (id),
    CONSTRAINT role_assignment_unique UNIQUE (account_id, role_id, scope_type, scope_id),
    CONSTRAINT role_assignment_scope_type_valid
        CHECK (scope_type IN ('ORGANIZATION', 'BRANCH', 'WAREHOUSE'))
);

-- The hot path: read on every authenticated request to build the caller's grants.
CREATE INDEX role_assignment_account_idx ON identity.role_assignment (account_id);
CREATE INDEX role_assignment_role_idx ON identity.role_assignment (role_id);

-- ---------------------------------------------------------------- sessions
--
-- Refresh tokens live 30 days, which is only safe because of what is stored here: the token is
-- hashed, rotation is single-use, a family is revoked as a unit on reuse, and each token is bound
-- to the device that obtained it. Plan 02 §10.

CREATE TABLE identity.refresh_token
(
    id                 uuid PRIMARY KEY    DEFAULT uuidv7(),
    account_id         uuid        NOT NULL,

    -- SHA-256, never the token. A database dump must not be a set of working sessions.
    token_hash         varchar(64) NOT NULL,
    -- The rotation chain. Presenting an already-rotated token revokes every row sharing this id,
    -- because the only way that happens is that someone kept a copy.
    family_id          uuid        NOT NULL,
    -- When the sign-in that started this family happened, copied unchanged into every successor.
    -- Caps each successor's expiry at this instant plus the configured maximum, so a session has
    -- an absolute end however often it is refreshed. issued_at/expires_at alone do not bound
    -- this: rotation would otherwise hand each successor a fresh full window, forever, and an
    -- open client would refresh a thirty-day token into a permanent one.
    family_started_at  timestamptz NOT NULL,

    -- SHA-256 of the client's X-Device-Id. A token that leaks off the device is inert elsewhere.
    device_id_hash     varchar(64) NOT NULL,
    -- Display only, for the session list. Derived from a User-Agent, which is caller-supplied and
    -- trivially forged, so it must never take part in an authorization decision.
    device_label       varchar(100),

    -- varchar, not inet. These are shown in a session list and never queried by subnet, and
    -- inet would force a Hibernate type mapping or a native cast on every write for no gain.
    -- 45 characters holds an IPv6 address with a zone index.
    ip_first_seen      varchar(45),
    ip_last_seen       varchar(45),

    issued_at          timestamptz NOT NULL DEFAULT now(),
    expires_at         timestamptz NOT NULL,
    last_used_at       timestamptz,
    revoked_at         timestamptz,
    replaced_by        uuid,

    CONSTRAINT refresh_token_account_fk FOREIGN KEY (account_id)
        REFERENCES identity.account (id) ON DELETE CASCADE,
    CONSTRAINT refresh_token_hash_unique UNIQUE (token_hash),
    CONSTRAINT refresh_token_expiry_after_issue CHECK (expires_at > issued_at),
    -- A family cannot begin after a token in it was issued.
    CONSTRAINT refresh_token_family_start_sane CHECK (family_started_at <= issued_at)
);

-- Listing a user's live sessions, and revoking them all at once.
CREATE INDEX refresh_token_account_active_idx
    ON identity.refresh_token (account_id) WHERE revoked_at IS NULL;
-- Revoking a whole family on reuse or device mismatch.
CREATE INDEX refresh_token_family_idx ON identity.refresh_token (family_id);

-- Nothing deletes from this table on its own; every sign-in and every refresh adds a row, so it
-- grows with traffic rather than with headcount. A row becomes deletable once it can no longer
-- authenticate anything AND is old enough to be useless as evidence — a revoked token is what
-- reuse detection points at when explaining a theft. Plain, not partial: a predicate naming now()
-- is rejected, because Postgres requires index predicates to be IMMUTABLE. Ordering by issued_at
-- is enough — the sweep's selective term is "older than the retention window."
CREATE INDEX refresh_token_prunable_idx ON identity.refresh_token (issued_at);

COMMENT ON COLUMN identity.refresh_token.family_started_at IS
    'The sign-in that began this rotation chain, copied unchanged into every successor. Caps the '
        'expiry of each successor so a session has an absolute end, however often it is refreshed.';
