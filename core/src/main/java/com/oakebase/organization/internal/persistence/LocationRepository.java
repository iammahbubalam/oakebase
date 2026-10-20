package com.oakebase.organization.internal.persistence;

import com.oakebase.organization.api.type.LocationUsage;
import com.oakebase.organization.internal.domain.Location;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Module-private. Other modules reach locations through {@code organization.api.LocationQuery}.
 *
 * <p>Every recursive query here is depth-capped at 32 and walks the tree from one starting point, never the
 * whole table: the authorization path runs them on every request, and a loop - which the database refuses
 * and the service never creates - must not be able to hang it.
 */
public interface LocationRepository extends JpaRepository<Location, UUID> {

    boolean existsByOrganizationIdAndCode(UUID organizationId, Code code);

    /** Guards archiving an organization that still has live locations (the system one does not count). */
    boolean existsByOrganizationIdAndStatusAndUsage(UUID organizationId, LifecycleStatus status, LocationUsage usage);

    /** Guards archiving a location that still has live sub-locations. */
    boolean existsByParentLocationIdAndStatus(UUID parentLocationId, LifecycleStatus status);

    /** Guards archiving an org unit that still operates live locations. */
    boolean existsByOperatedByOrgUnitIdAndStatus(UUID orgUnitId, LifecycleStatus status);

    Optional<Location> findByOrganizationIdAndUsage(UUID organizationId, LocationUsage usage);

    /** The owning organization without loading the location - one indexed column read. */
    @Query("select l.organizationId from Location l where l.id = :id")
    Optional<UUID> findOrganizationIdById(@Param("id") UUID id);

    /**
     * Explicit fetch join, never an eager collection: an eager {@code @ElementCollection} costs one extra
     * select per row on every {@code findAllById} (guide §6.2).
     */
    @Query("select distinct l from Location l left join fetch l.capabilities where l.id in :ids")
    List<Location> findAllWithCapabilities(@Param("ids") Collection<UUID> ids);

    @Query("select distinct l from Location l left join fetch l.capabilities where l.organizationId = :organizationId")
    List<Location> findAllByOrganizationWithCapabilities(@Param("organizationId") UUID organizationId);

    /** Backs {@code LocationQuery.refsOf} - one {@code IN} query, the primary key serves it. */
    @Query("select l.id as id, l.code as code, l.name as name from Location l where l.id in :ids")
    List<RefRow> refsByIdIn(@Param("ids") Collection<UUID> ids);

    interface RefRow {
        UUID getId();

        Code getCode();

        String getName();
    }

    /**
     * Serialises every structure write of one organization (rule 21). Held until the transaction ends. The
     * cycle trigger cannot see another transaction's uncommitted move, so two concurrent moves that would
     * together make a loop are ordered here instead.
     */
    /**
     * The location's status, read under a shared row lock held to the end of the transaction: any number of
     * writers may hold it together, and an archive (which takes {@link #lockForArchive}) waits for all of them -
     * and they for it. Read from the locked row itself, never from the persistence context, so it cannot be stale.
     */
    @Query(value = "select status from organization.location where id = :id for share", nativeQuery = true)
    Optional<String> holdStatus(@Param("id") UUID id);

    /** The exclusive counterpart of {@link #holdStatus}: taken by an archive before it asks whether anything still uses the location. */
    @Query(value = "select cast(id as text) from organization.location where id = :id for update", nativeQuery = true)
    Optional<String> lockForArchive(@Param("id") UUID id);

    @Query(value = "select cast(pg_advisory_xact_lock(hashtextextended(:key, 0)) as text)", nativeQuery = true)
    String lockStructure(@Param("key") String key);

    /**
     * Everything that contains a location, for the authorization engine: its ancestor locations, its
     * effective org unit and that unit's ancestors, and its organization - <strong>nearest first</strong>, ordered
     * explicitly (core plan 42's "most specific wins" reads this order, and a recursive query has none of its own). One statement.
     */
    @Query(value = """
            WITH RECURSIVE up(id, parent_id, unit_id, depth) AS (
                SELECT l.id, l.parent_location_id, l.operated_by_org_unit_id, 0
                FROM organization.location l WHERE l.id = :id
                UNION
                SELECT p.id, p.parent_location_id, p.operated_by_org_unit_id, up.depth + 1
                FROM organization.location p JOIN up ON p.id = up.parent_id
                WHERE up.depth < 32),
            units(id, parent_id, depth) AS (
                SELECT u.id, u.parent_org_unit_id, 0
                FROM organization.org_unit u
                WHERE u.id = (SELECT unit_id FROM up WHERE unit_id IS NOT NULL ORDER BY depth LIMIT 1)
                UNION
                SELECT p.id, p.parent_org_unit_id, units.depth + 1
                FROM organization.org_unit p JOIN units ON p.id = units.parent_id
                WHERE units.depth < 32)
            SELECT type, id FROM (
                SELECT 'LOCATION' AS type, id AS id, 1 AS rank, depth FROM up WHERE id <> :id
                UNION ALL SELECT 'ORG_UNIT', id, 2, depth FROM units
                UNION ALL SELECT 'ORGANIZATION', organization_id, 3, 0 FROM organization.location WHERE id = :id
            ) containers ORDER BY rank, depth
            """, nativeQuery = true)
    List<ScopeRow> containersOf(@Param("id") UUID id);

    interface ScopeRow {
        String getType();

        UUID getId();
    }

    /** The org unit that answers for each location: its own, else the nearest ancestor location's. */
    @Query(value = """
            WITH RECURSIVE up(start_id, parent_id, unit_id, depth) AS (
                SELECT l.id, l.parent_location_id, l.operated_by_org_unit_id, 0
                FROM organization.location l WHERE l.id IN (:ids)
                UNION ALL
                SELECT up.start_id, p.parent_location_id, p.operated_by_org_unit_id, up.depth + 1
                FROM organization.location p JOIN up ON p.id = up.parent_id
                WHERE up.depth < 32)
            SELECT DISTINCT ON (start_id) start_id AS "locationId", unit_id AS "orgUnitId"
            FROM up WHERE unit_id IS NOT NULL ORDER BY start_id, depth
            """, nativeQuery = true)
    List<EffectiveUnitRow> effectiveOrgUnits(@Param("ids") Collection<UUID> ids);

    interface EffectiveUnitRow {
        UUID getLocationId();

        UUID getOrgUnitId();
    }

    /**
     * The locations reached by grants at org units and at locations (an organization-wide grant is
     * answered before this is asked). Must agree with {@link #containersOf}: a grant at an org unit reaches
     * the locations whose EFFECTIVE org unit is that unit or beneath it - so the walk down from a unit's
     * locations does not enter a sub-location that names a different org unit of its own - and a grant at
     * a location reaches everything beneath it regardless.
     */
    @Query(value = """
            WITH RECURSIVE unit_tree(id, depth) AS (
                SELECT u.id, 0 FROM organization.org_unit u
                WHERE u.organization_id = :organizationId AND u.id IN (:unitIds)
                UNION
                SELECT c.id, t.depth + 1 FROM organization.org_unit c JOIN unit_tree t ON c.parent_org_unit_id = t.id
                WHERE t.depth < 32),
            by_unit(id, depth) AS (
                SELECT l.id, 0 FROM organization.location l
                WHERE l.organization_id = :organizationId AND l.operated_by_org_unit_id IN (SELECT id FROM unit_tree)
                UNION
                SELECT c.id, r.depth + 1 FROM organization.location c JOIN by_unit r ON c.parent_location_id = r.id
                WHERE c.operated_by_org_unit_id IS NULL AND r.depth < 32),
            by_location(id, depth) AS (
                SELECT l.id, 0 FROM organization.location l
                WHERE l.organization_id = :organizationId AND l.id IN (:locationIds)
                UNION
                SELECT c.id, r.depth + 1 FROM organization.location c JOIN by_location r ON c.parent_location_id = r.id
                WHERE r.depth < 32)
            SELECT id FROM by_unit UNION SELECT id FROM by_location
            """, nativeQuery = true)
    List<UUID> reachableBy(@Param("organizationId") UUID organizationId,
                           @Param("unitIds") Collection<UUID> unitIds,
                           @Param("locationIds") Collection<UUID> locationIds);

    /** A location and everything beneath it, with its depth below the root (the root is 0). */
    @Query(value = """
            WITH RECURSIVE down(id, depth) AS (
                SELECT l.id, 0 FROM organization.location l WHERE l.id = :id
                UNION
                SELECT c.id, d.depth + 1 FROM organization.location c JOIN down d ON c.parent_location_id = d.id
                WHERE d.depth < 32)
            SELECT id AS id, depth AS depth FROM down
            """, nativeQuery = true)
    List<DepthRow> subtreeOf(@Param("id") UUID id);

    /** The number of locations from this one up to the top of its tree, itself included. */
    @Query(value = """
            WITH RECURSIVE up(id, parent_id, depth) AS (
                SELECT l.id, l.parent_location_id, 1 FROM organization.location l WHERE l.id = :id
                UNION
                SELECT p.id, p.parent_location_id, up.depth + 1
                FROM organization.location p JOIN up ON p.id = up.parent_id WHERE up.depth < 33)
            SELECT coalesce(max(depth), 0) FROM up
            """, nativeQuery = true)
    int depthOf(@Param("id") UUID id);

    interface DepthRow {
        UUID getId();

        int getDepth();
    }
}
