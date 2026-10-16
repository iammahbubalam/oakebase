-- Oakebase baseline.
--
-- Creates one schema per module and the platform tables that every module relies on.
-- Module tables live in their own migrations; this file owns only the foundation.
--
-- See docs/architecture/02-architecture-specification.md §7.
--
-- Identifiers: UUIDv7 everywhere. Time-ordered, so inserts append rather than scatter the index,
-- and an aggregate holds its identity before it is persisted. Two stable generators, no hand-rolled
-- code: Hibernate's @UuidGenerator(style = VERSION_7) for JPA entities, and this DEFAULT uuidv7()
-- for rows written by raw SQL — which also acts as a backstop if an id is ever omitted.
--
-- Timestamps: two distinct meanings, never collapsed into one column.
--   occurred_at  when the event happened in the business  → reports, ledgers, period filtering
--   created_at   when this system was told about it       → audit, debugging
-- They match when work is entered as it happens and diverge whenever it is not: goods received
-- Thursday and keyed on Sunday, a June expense posted on 3 July. Business dates are timestamptz,
-- never date, because two movements on the same afternoon still need a definite order.

-- ---------------------------------------------------------------- schemas
-- One schema per module. Cross-schema access is visible in review, and it makes the
-- first step of any future extraction already done. Spec §7.1.

CREATE SCHEMA IF NOT EXISTS platform;
CREATE SCHEMA IF NOT EXISTS identity;
CREATE SCHEMA IF NOT EXISTS organization;
CREATE SCHEMA IF NOT EXISTS catalog;
CREATE SCHEMA IF NOT EXISTS partner;
CREATE SCHEMA IF NOT EXISTS inventory;
CREATE SCHEMA IF NOT EXISTS accounting;
CREATE SCHEMA IF NOT EXISTS purchasing;
CREATE SCHEMA IF NOT EXISTS sales;

-- ---------------------------------------------------------------- append-only guard
--
-- Spec §7.5 calls for REVOKE UPDATE, DELETE on ledger tables. A revoked grant does not
-- constrain the table owner, and this deployment connects as the owner, so the guard is a
-- trigger instead: it fires for every role including the owner. Grants can be layered on top
-- later if a separate application role is introduced.
--
-- Attach to every append-only table. Not to `outbox` or `idempotency_key` — both are
-- legitimately mutated as they are processed.

CREATE OR REPLACE FUNCTION platform.forbid_mutation() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'table %.% is append-only; % is not permitted',
        TG_TABLE_SCHEMA, TG_TABLE_NAME, TG_OP
        USING ERRCODE = 'restrict_violation';
END;
$$;

COMMENT ON FUNCTION platform.forbid_mutation() IS
    'Blocks UPDATE and DELETE on append-only tables. Corrections are reversing entries.';

-- ---------------------------------------------------------------- idempotency
--
-- Every state-changing endpoint carries an Idempotency-Key. A replay returns the stored
-- response and creates nothing. Spec §13.2.

CREATE TABLE platform.idempotency_key
(
    id              uuid PRIMARY KEY DEFAULT uuidv7(),
    endpoint        varchar(200) NOT NULL,
    key_value       varchar(200) NOT NULL,
    request_hash    varchar(64)  NOT NULL,
    response_status integer,
    response_body   jsonb,
    created_at      timestamptz  NOT NULL DEFAULT now(),
    completed_at    timestamptz,

    CONSTRAINT idempotency_key_unique UNIQUE (endpoint, key_value)
);

COMMENT ON COLUMN platform.idempotency_key.request_hash IS
    'Hash of the request body. Same key with a different body is a conflict, not a replay.';

-- ---------------------------------------------------------------- outbox
--
-- Our transactional outbox. The event row is written in the same transaction as the state
-- change, so either both land or neither does. A scheduled poller drains it with
-- SELECT ... FOR UPDATE SKIP LOCKED. No broker, no modularity framework. Spec §11.2.

CREATE TABLE platform.outbox
(
    id             uuid PRIMARY KEY DEFAULT uuidv7(),
    event_type     varchar(200) NOT NULL,
    aggregate_type varchar(100),
    aggregate_id   uuid,
    payload        jsonb        NOT NULL,
    correlation_id varchar(64),
    occurred_at    timestamptz  NOT NULL DEFAULT now(),
    published_at   timestamptz,
    attempts       integer      NOT NULL DEFAULT 0,
    last_error     text
);

-- The poller's only query: oldest unpublished first.
CREATE INDEX outbox_unpublished_idx
    ON platform.outbox (occurred_at)
    WHERE published_at IS NULL;

-- ---------------------------------------------------------------- audit log
--
-- Business-significant actions: who, what, when, where, before, after, why. Append-only,
-- written off the request path. Distinct from the created_at/updated_at columns that every
-- mutable table carries. Spec §4.13.

CREATE TABLE platform.audit_log
(
    id             uuid PRIMARY KEY DEFAULT uuidv7(),
    occurred_at    timestamptz  NOT NULL DEFAULT now(),
    actor_id       uuid,
    action         varchar(100) NOT NULL,
    entity_type    varchar(100) NOT NULL,
    entity_id      uuid,
    before_state   jsonb,
    after_state    jsonb,
    reason         text,
    correlation_id varchar(64)
);

CREATE INDEX audit_log_entity_idx ON platform.audit_log (entity_type, entity_id, occurred_at DESC);
CREATE INDEX audit_log_actor_idx ON platform.audit_log (actor_id, occurred_at DESC);

CREATE TRIGGER audit_log_append_only
    BEFORE UPDATE OR DELETE
    ON platform.audit_log
    FOR EACH ROW
EXECUTE FUNCTION platform.forbid_mutation();

-- ---------------------------------------------------------------- document numbering
--
-- One counter per scope (the organization, for every document type today), series and period. Incremented under SELECT ... FOR UPDATE inside
-- the document transaction, which serialises document creation within a series — a deliberate
-- trade, because gapless numbering may be a statutory requirement. Spec §14.3, open question Q-1.
--
-- period_key is a plain string ('2026-2027', or 'ALL' for series that do not reset) rather than
-- a nullable fiscal_year_id, because a nullable column cannot carry its weight in a primary key.

CREATE TABLE platform.document_sequence
(
    scope_id   uuid        NOT NULL,
    series     varchar(50) NOT NULL,
    period_key varchar(20) NOT NULL DEFAULT 'ALL',
    prefix     varchar(20) NOT NULL DEFAULT '',
    next_value bigint      NOT NULL DEFAULT 1,
    updated_at timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT document_sequence_pk PRIMARY KEY (scope_id, series, period_key),
    CONSTRAINT document_sequence_next_value_positive CHECK (next_value > 0)
);
