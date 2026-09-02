-- Workforce identity: staff accounts, roles, permissions, scoped assignments, sessions.
--
-- Staff only. Customers will live in `ecom` and supplier logins in `partner`, each owning its own
-- accounts table — different columns, different lifecycles, and a bug in customer sign-up must
-- have no code path to the table that grants ACCOUNTING.POST. Plan 02 §2.

-- ---------------------------------------------------------------- account

CREATE TABLE identity.account
(
    id              uuid PRIMARY KEY     DEFAULT uuidv7(),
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

COMMENT ON COLUMN identity.account.password_hash IS
    'BCrypt. Never a raw password, never a reversible encoding.';
COMMENT ON TABLE identity.account IS
    'Staff. No organization_id: scope comes from role assignments, so a user spanning two '
        'organizations is two assignments rather than a schema change.';

-- ---------------------------------------------------------------- role

CREATE TABLE identity.role
(
    id          uuid PRIMARY KEY     DEFAULT uuidv7(),
    code        varchar(50)  NOT NULL,
    name        varchar(100) NOT NULL,
    description varchar(500),
    -- Seeded roles: assignable, never editable or deletable. Without this, SUPER_ADMIN is one
    -- careless UPDATE away from harmless.
    system_role boolean      NOT NULL DEFAULT false,
    status      varchar(20)  NOT NULL DEFAULT 'ACTIVE',

    created_at  timestamptz  NOT NULL DEFAULT now(),
    created_by  uuid,
    updated_at  timestamptz  NOT NULL DEFAULT now(),
    updated_by  uuid,
    version     bigint       NOT NULL DEFAULT 0,

    CONSTRAINT role_code_unique UNIQUE (code),
    CONSTRAINT role_status_valid CHECK (status IN ('ACTIVE', 'ARCHIVED'))
);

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
    id             uuid PRIMARY KEY    DEFAULT uuidv7(),
    account_id     uuid        NOT NULL,

    -- SHA-256, never the token. A database dump must not be a set of working sessions.
    token_hash     varchar(64) NOT NULL,
    -- The rotation chain. Presenting an already-rotated token revokes every row sharing this id,
    -- because the only way that happens is that someone kept a copy.
    family_id      uuid        NOT NULL,

    -- SHA-256 of the client's X-Device-Id. A token that leaks off the device is inert elsewhere.
    device_id_hash varchar(64) NOT NULL,
    -- Display only, for the session list. Derived from a User-Agent, which is caller-supplied and
    -- trivially forged, so it must never take part in an authorization decision.
    device_label   varchar(100),

    -- varchar, not inet. These are shown in a session list and never queried by subnet, and
    -- inet would force a Hibernate type mapping or a native cast on every write for no gain.
    -- 45 characters holds an IPv6 address with a zone index.
    ip_first_seen  varchar(45),
    ip_last_seen   varchar(45),

    issued_at      timestamptz NOT NULL DEFAULT now(),
    expires_at     timestamptz NOT NULL,
    last_used_at   timestamptz,
    revoked_at     timestamptz,
    replaced_by    uuid,

    CONSTRAINT refresh_token_account_fk FOREIGN KEY (account_id)
        REFERENCES identity.account (id) ON DELETE CASCADE,
    CONSTRAINT refresh_token_hash_unique UNIQUE (token_hash),
    CONSTRAINT refresh_token_expiry_after_issue CHECK (expires_at > issued_at)
);

-- Listing a user's live sessions, and revoking them all at once.
CREATE INDEX refresh_token_account_active_idx
    ON identity.refresh_token (account_id) WHERE revoked_at IS NULL;
-- Revoking a whole family on reuse or device mismatch.
CREATE INDEX refresh_token_family_idx ON identity.refresh_token (family_id);
