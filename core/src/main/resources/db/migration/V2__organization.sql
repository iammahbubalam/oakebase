-- Organization, and the two trees beneath it that say who is responsible and where things are.
--
-- The structural spine every other module scopes to. Plan: docs/core/plans/25-location-and-org-unit-model.md
--
--   organization  whose books?              the legal company: chart of accounts, fiscal year, numbering
--   org_unit      who is responsible?       region -> area -> branch, department, team. Optional.
--   location      where is it physically?   a store and its back room, a distribution centre, a
--                                           factory and its lines, an office.
-- A location is OPERATED BY an org unit. What a location may DO is its capabilities (HOLD_STOCK, SELL,
-- RECEIVE), not its type: a store sells, a warehouse that starts selling business-to-business just has
-- SELL switched on. Stock moves between any two locations by a stock transfer (inventory).
--
-- Foreign keys are used freely here because every table belongs to the same module.
-- Cross-module references elsewhere are plain uuid columns with no constraint (spec §7.1).
--
-- `code` on every table is a business key: set once, never updated. It appears inside
-- document numbers (SO-DHK-2026-000042), so changing it would orphan every historical document
-- that quotes it. Enforced in the aggregate, not by the database - Postgres has no "immutable
-- column" constraint short of a trigger, and one trigger per column is not worth the noise.

-- ---------------------------------------------------------------- organization

CREATE TABLE organization.organization
(
    id                      uuid PRIMARY KEY     DEFAULT uuidv7(),
    code                    varchar(20)  NOT NULL,
    name                    varchar(200) NOT NULL,
    legal_name              varchar(200),
    bin                     varchar(20),
    base_currency           varchar(3)   NOT NULL DEFAULT 'BDT',
    fiscal_year_start_month smallint     NOT NULL DEFAULT 7,
    timezone                varchar(50)  NOT NULL DEFAULT 'Asia/Dhaka',
    status                  varchar(20)  NOT NULL DEFAULT 'ACTIVE',

    created_at              timestamptz  NOT NULL DEFAULT now(),
    created_by              uuid,
    updated_at              timestamptz  NOT NULL DEFAULT now(),
    updated_by              uuid,
    version                 bigint       NOT NULL DEFAULT 0,

    CONSTRAINT organization_code_unique UNIQUE (code),
    CONSTRAINT organization_status_valid CHECK (status IN ('ACTIVE', 'ARCHIVED')),
    CONSTRAINT organization_fiscal_month_valid CHECK (fiscal_year_start_month BETWEEN 1 AND 12),
    CONSTRAINT organization_currency_valid CHECK (base_currency ~ '^[A-Z]{3}$')
);

COMMENT ON COLUMN organization.organization.bin IS
    'Business Identification Number — NBR VAT registration.';
COMMENT ON COLUMN organization.organization.fiscal_year_start_month IS
    'Month the fiscal year opens. 7 = July, the Bangladesh convention. Accounting reads this.';
COMMENT ON COLUMN organization.organization.timezone IS
    'IANA zone. Everything is stored UTC, but a daily close needs to know when the day ended: '
        'without this, day boundaries and fiscal period edges silently run six hours early.';

-- ================================================================ org units and locations
--
-- Same organization is enforced by the database: every parent / org unit reference is a composite FK
-- on (organization_id, id), so a tree can never cross two companies.
--
-- Loops are refused by a trigger below, and every recursive read is depth-capped as well: the
-- authorization path walks these trees on every request, so a loop here would hang the system.

-- ---------------------------------------------------------------- location_type
--
-- The business's own word for a kind of location (Store, Warehouse, Showroom…). organization_id NULL
-- is a system type seeded by V3, read-only and visible to every company; a value is a company's own.
-- Code never branches on a type's code (rule 20). What a type carries is its DEFAULT capabilities,
-- copied onto a new location — editing a type later never changes locations that already exist.

CREATE TABLE organization.location_type
(
    id              uuid PRIMARY KEY     DEFAULT uuidv7(),
    organization_id uuid REFERENCES organization.organization (id),
    code            varchar(20)  NOT NULL,
    name            varchar(100) NOT NULL,
    status          varchar(20)  NOT NULL DEFAULT 'ACTIVE',

    created_at      timestamptz  NOT NULL DEFAULT now(),
    created_by      uuid,
    updated_at      timestamptz  NOT NULL DEFAULT now(),
    updated_by      uuid,
    version         bigint       NOT NULL DEFAULT 0,

    CONSTRAINT location_type_status_valid CHECK (status IN ('ACTIVE', 'ARCHIVED'))
);

-- Two partial indexes because UNIQUE (organization_id, code) treats every NULL organization as
-- different: system codes need their own, as identity.role does for platform roles.
CREATE UNIQUE INDEX location_type_code_system
    ON organization.location_type (code) WHERE organization_id IS NULL;
CREATE UNIQUE INDEX location_type_code_company
    ON organization.location_type (organization_id, code) WHERE organization_id IS NOT NULL;

CREATE TABLE organization.location_type_capability
(
    location_type_id uuid        NOT NULL REFERENCES organization.location_type (id),
    capability       varchar(20) NOT NULL,

    PRIMARY KEY (location_type_id, capability),
    -- Only what code checks today (rule 18). PRODUCE, POS, SERVICE… arrive with the module that
    -- checks them, by widening this list.
    CONSTRAINT location_type_capability_valid CHECK (capability IN ('HOLD_STOCK', 'SELL', 'RECEIVE'))
);

-- ---------------------------------------------------------------- org_unit
--
-- `kind` is a free label (REGION, AREA, BRANCH, DEPARTMENT, TEAM…), not a table: no rule reads it.
-- A table is added the day a rule needs one.

CREATE TABLE organization.org_unit
(
    id                 uuid PRIMARY KEY     DEFAULT uuidv7(),
    organization_id    uuid         NOT NULL REFERENCES organization.organization (id),
    parent_org_unit_id uuid,
    kind               varchar(30)  NOT NULL,
    code               varchar(20)  NOT NULL,
    name               varchar(200) NOT NULL,
    status             varchar(20)  NOT NULL DEFAULT 'ACTIVE',

    created_at         timestamptz  NOT NULL DEFAULT now(),
    created_by         uuid,
    updated_at         timestamptz  NOT NULL DEFAULT now(),
    updated_by         uuid,
    version            bigint       NOT NULL DEFAULT 0,

    CONSTRAINT org_unit_code_unique UNIQUE (organization_id, code),
    -- The target of every composite same-organization FK that points at an org unit.
    CONSTRAINT org_unit_org_id_unique UNIQUE (organization_id, id),
    CONSTRAINT org_unit_parent_same_org FOREIGN KEY (organization_id, parent_org_unit_id)
        REFERENCES organization.org_unit (organization_id, id),
    CONSTRAINT org_unit_not_own_parent CHECK (parent_org_unit_id IS NULL OR parent_org_unit_id <> id),
    CONSTRAINT org_unit_kind_not_blank CHECK (length(btrim(kind)) > 0),
    CONSTRAINT org_unit_status_valid CHECK (status IN ('ACTIVE', 'ARCHIVED'))
);

CREATE INDEX org_unit_parent_idx ON organization.org_unit (organization_id, parent_org_unit_id);
CREATE INDEX org_unit_organization_status_idx ON organization.org_unit (organization_id, status);

-- ---------------------------------------------------------------- location
--
-- `usage` is the one fixed vocabulary the code depends on: INTERNAL is an ordinary location, TRANSIT is
-- the single system "In transit" location per organization where stock sits between a dispatch and its
-- receiving. Everything else a business calls its places is a location_type.
--
-- Sub-locations (a back room inside a store, a cold room inside a distribution centre) are separately
-- managed areas, not bins or shelves: moving-average cost is kept per stock-holding location, and
-- bins, when they come, are a warehouse-operations table UNDER a location.

CREATE TABLE organization.location
(
    id                      uuid PRIMARY KEY     DEFAULT uuidv7(),
    organization_id         uuid         NOT NULL REFERENCES organization.organization (id),
    parent_location_id      uuid,
    usage                   varchar(20)  NOT NULL DEFAULT 'INTERNAL',
    location_type_id        uuid REFERENCES organization.location_type (id),
    operated_by_org_unit_id uuid,
    code                    varchar(20)  NOT NULL,
    name                    varchar(200) NOT NULL,

    address_line1           varchar(200),
    address_line2           varchar(200),
    address_city            varchar(100),
    address_district        varchar(100),
    address_postal_code     varchar(20),
    address_country         varchar(2),
    phone                   varchar(50),
    email                   varchar(200),

    status                  varchar(20)  NOT NULL DEFAULT 'ACTIVE',

    created_at              timestamptz  NOT NULL DEFAULT now(),
    created_by              uuid,
    updated_at              timestamptz  NOT NULL DEFAULT now(),
    updated_by              uuid,
    version                 bigint       NOT NULL DEFAULT 0,

    CONSTRAINT location_code_unique UNIQUE (organization_id, code),
    CONSTRAINT location_org_id_unique UNIQUE (organization_id, id),
    CONSTRAINT location_parent_same_org FOREIGN KEY (organization_id, parent_location_id)
        REFERENCES organization.location (organization_id, id),
    CONSTRAINT location_org_unit_same_org FOREIGN KEY (organization_id, operated_by_org_unit_id)
        REFERENCES organization.org_unit (organization_id, id),
    CONSTRAINT location_usage_valid CHECK (usage IN ('INTERNAL', 'TRANSIT')),
    CONSTRAINT location_not_own_parent CHECK (parent_location_id IS NULL OR parent_location_id <> id),
    -- A real location has a type; the system location has none and stands alone.
    CONSTRAINT location_type_iff_internal CHECK ((usage = 'INTERNAL') = (location_type_id IS NOT NULL)),
    CONSTRAINT location_system_stands_alone CHECK (usage = 'INTERNAL'
        OR (parent_location_id IS NULL AND operated_by_org_unit_id IS NULL)),
    CONSTRAINT location_status_valid CHECK (status IN ('ACTIVE', 'ARCHIVED')),
    CONSTRAINT location_country_valid CHECK (address_country IS NULL OR address_country ~ '^[A-Z]{2}$')
);

-- At most one system location of each usage per organization.
CREATE UNIQUE INDEX location_one_system_per_usage
    ON organization.location (organization_id, usage) WHERE usage <> 'INTERNAL';
CREATE INDEX location_parent_idx ON organization.location (organization_id, parent_location_id);
CREATE INDEX location_org_unit_idx ON organization.location (organization_id, operated_by_org_unit_id)
    WHERE operated_by_org_unit_id IS NOT NULL;
CREATE INDEX location_type_idx ON organization.location (location_type_id);
CREATE INDEX location_organization_status_idx ON organization.location (organization_id, status);

CREATE TABLE organization.location_capability
(
    location_id uuid        NOT NULL REFERENCES organization.location (id),
    capability  varchar(20) NOT NULL,

    PRIMARY KEY (location_id, capability),
    CONSTRAINT location_capability_valid CHECK (capability IN ('HOLD_STOCK', 'SELL', 'RECEIVE'))
);

COMMENT ON COLUMN organization.location.usage IS
    'INTERNAL an ordinary location · TRANSIT the organization''s system "In transit" location. The only '
        'values code depends on; a business''s own kinds are location_type rows.';
COMMENT ON TABLE organization.location_capability IS
    'What a location is allowed to do: HOLD_STOCK stock can arrive here · SELL a sale can be made here · '
        'RECEIVE goods can come in from a supplier. Each module checks its own (rule 18). Stock can always '
        'leave a location, so switching HOLD_STOCK off never strands stock.';

-- ---------------------------------------------------------------- tree guards
--
-- A loop, or a chain deeper than 32, is refused for ANY writer - the service, a repair script, a future
-- importer. The authorization path walks these trees on every request, so a loop would be an outage.
--
-- Depth counts the whole subtree being moved, not only the ancestors of the row written. Concurrent writers
-- are serialised by the organization's structure advisory lock, taken here too, so even two raw writers
-- each moving one node under the other cannot both commit. The trigger runs only when the parent is set or
-- changes: an ordinary rename pays nothing.

CREATE FUNCTION organization.assert_location_tree() RETURNS trigger
    LANGUAGE plpgsql AS
$$
DECLARE
    walk   uuid    := NEW.parent_location_id;
    hops   integer := 0;
    height integer := 0;
BEGIN
    -- The same advisory lock the service takes (LocationRepository.lockStructure), so a raw writer racing the
    -- application - or another raw writer - cannot plant a loop between two uncommitted moves. Taking it twice in
    -- one transaction is free.
    PERFORM pg_advisory_xact_lock(hashtextextended('org-structure:' || NEW.organization_id, 0));
    WHILE walk IS NOT NULL
        LOOP
            IF walk = NEW.id THEN
                RAISE EXCEPTION 'location % would become its own ancestor', NEW.id USING ERRCODE = '23514';
            END IF;
            hops := hops + 1;
            IF hops >= 32 THEN
                RAISE EXCEPTION 'location % sits more than 32 levels deep', NEW.id USING ERRCODE = '23514';
            END IF;
            SELECT parent_location_id INTO walk FROM organization.location WHERE id = walk;
        END LOOP;
    IF TG_OP = 'UPDATE' THEN
        -- Moving a subtree: its deepest node ends up hops + height levels below the top.
        WITH RECURSIVE down(id, depth) AS (
            SELECT c.id, 1 FROM organization.location c WHERE c.parent_location_id = NEW.id
            UNION
            SELECT c.id, d.depth + 1 FROM organization.location c JOIN down d ON c.parent_location_id = d.id WHERE d.depth < 33)
        SELECT coalesce(max(depth), 0) INTO height FROM down;
        IF hops + height >= 32 THEN
            RAISE EXCEPTION 'location % would put part of its own subtree more than 32 levels deep', NEW.id
                USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END
$$;

CREATE TRIGGER location_tree_ins
    BEFORE INSERT
    ON organization.location
    FOR EACH ROW
    WHEN (NEW.parent_location_id IS NOT NULL)
EXECUTE FUNCTION organization.assert_location_tree();

CREATE TRIGGER location_tree_upd
    BEFORE UPDATE OF parent_location_id
    ON organization.location
    FOR EACH ROW
    WHEN (NEW.parent_location_id IS NOT NULL AND NEW.parent_location_id IS DISTINCT FROM OLD.parent_location_id)
EXECUTE FUNCTION organization.assert_location_tree();

CREATE FUNCTION organization.assert_org_unit_tree() RETURNS trigger
    LANGUAGE plpgsql AS
$$
DECLARE
    walk   uuid    := NEW.parent_org_unit_id;
    hops   integer := 0;
    height integer := 0;
BEGIN
    -- The same advisory lock the service takes (LocationRepository.lockStructure), so a raw writer racing the
    -- application - or another raw writer - cannot plant a loop between two uncommitted moves. Taking it twice in
    -- one transaction is free.
    PERFORM pg_advisory_xact_lock(hashtextextended('org-structure:' || NEW.organization_id, 0));
    WHILE walk IS NOT NULL
        LOOP
            IF walk = NEW.id THEN
                RAISE EXCEPTION 'org unit % would become its own ancestor', NEW.id USING ERRCODE = '23514';
            END IF;
            hops := hops + 1;
            IF hops >= 32 THEN
                RAISE EXCEPTION 'org unit % sits more than 32 levels deep', NEW.id USING ERRCODE = '23514';
            END IF;
            SELECT parent_org_unit_id INTO walk FROM organization.org_unit WHERE id = walk;
        END LOOP;
    IF TG_OP = 'UPDATE' THEN
        -- Moving a subtree: its deepest node ends up hops + height levels below the top.
        WITH RECURSIVE down(id, depth) AS (
            SELECT c.id, 1 FROM organization.org_unit c WHERE c.parent_org_unit_id = NEW.id
            UNION
            SELECT c.id, d.depth + 1 FROM organization.org_unit c JOIN down d ON c.parent_org_unit_id = d.id WHERE d.depth < 33)
        SELECT coalesce(max(depth), 0) INTO height FROM down;
        IF hops + height >= 32 THEN
            RAISE EXCEPTION 'org unit % would put part of its own subtree more than 32 levels deep', NEW.id
                USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END
$$;

CREATE TRIGGER org_unit_tree_ins
    BEFORE INSERT
    ON organization.org_unit
    FOR EACH ROW
    WHEN (NEW.parent_org_unit_id IS NOT NULL)
EXECUTE FUNCTION organization.assert_org_unit_tree();

CREATE TRIGGER org_unit_tree_upd
    BEFORE UPDATE OF parent_org_unit_id
    ON organization.org_unit
    FOR EACH ROW
    WHEN (NEW.parent_org_unit_id IS NOT NULL AND NEW.parent_org_unit_id IS DISTINCT FROM OLD.parent_org_unit_id)
EXECUTE FUNCTION organization.assert_org_unit_tree();

