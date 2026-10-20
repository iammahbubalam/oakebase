-- Business settings (core plan 42): what each ORGANIZATION has configured, without a code change.
--
-- One row per (organization, setting, place) that differs from the declared default; a missing row means "inherit":
-- the nearest place above, else the organization's value, else the default in code. Different organizations hold
-- different values for the same key - organization_id is on every row and every lookup.
--
-- The organization is stored although the place determines it, so a question "everything organization X has
-- configured" is one indexed read and a row can never be orphaned silently. There is no foreign key: the scope lives
-- in another module's schema (spec section 7.1), and the service verifies it on write.

-- Every write to a value - the first save and each change - takes the next number from this one sequence, so a version
-- is never reused for the same or any other row. That is what makes a stale If-Match harmless even after a value is
-- reverted and saved again (a per-row counter would restart at 1 and let an old quote overwrite the new value).
CREATE SEQUENCE platform.setting_version_seq;

CREATE TABLE platform.setting_value
(
    id              uuid PRIMARY KEY      DEFAULT uuidv7(),
    organization_id uuid         NOT NULL,
    setting_key     varchar(150) NOT NULL,
    scope_type      varchar(20)  NOT NULL,
    scope_id        uuid         NOT NULL,
    -- Validated against the setting's definition on every write; jsonb so one table holds every value type.
    value           jsonb        NOT NULL,

    created_at      timestamptz  NOT NULL DEFAULT now(),
    created_by      uuid,
    updated_at      timestamptz  NOT NULL DEFAULT now(),
    updated_by      uuid,
    -- The version the client sees in ETag / If-Match. Opaque: quote what you were shown. "No row" is version 0.
    version         bigint       NOT NULL DEFAULT nextval('platform.setting_version_seq'),

    -- Mirrors platform.api.security.ScopeType, like identity.role_assignment: a new scope type widens this CHECK.
    CONSTRAINT setting_value_scope_type_valid CHECK (scope_type IN ('ORGANIZATION', 'ORG_UNIT', 'LOCATION')),
    -- A value is a string, number, boolean or list; never a JSON null or object (no setting type produces one).
    CONSTRAINT setting_value_json_type CHECK (jsonb_typeof(value) IN ('string', 'number', 'boolean', 'array')),
    CONSTRAINT setting_value_unique UNIQUE (organization_id, setting_key, scope_type, scope_id)
);

COMMENT ON TABLE platform.setting_value IS
    'An organization''s configured value of one setting at one place. Absent = inherit. The definition (type, default, '
        'allowed places) lives in code; this table is only the values. Changes are audited (PLATFORM.SETTING_CHANGED).';
