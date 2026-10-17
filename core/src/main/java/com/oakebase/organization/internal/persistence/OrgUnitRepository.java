package com.oakebase.organization.internal.persistence;

import com.oakebase.organization.internal.domain.OrgUnit;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Module-private. Other modules reach org units through {@code organization.api.OrgUnitQuery}. */
public interface OrgUnitRepository extends JpaRepository<OrgUnit, UUID> {

    boolean existsByOrganizationIdAndCode(UUID organizationId, Code code);

    boolean existsByOrganizationIdAndStatus(UUID organizationId, LifecycleStatus status);

    boolean existsByParentOrgUnitIdAndStatus(UUID parentOrgUnitId, LifecycleStatus status);

    List<OrgUnit> findByOrganizationIdOrderByCodeAsc(UUID organizationId);

    @Query("select u.organizationId from OrgUnit u where u.id = :id")
    Optional<UUID> findOrganizationIdById(@Param("id") UUID id);

    /** Backs {@code OrgUnitQuery.refsOf} - one {@code IN} query. */
    @Query("select u.id as id, u.code as code, u.name as name from OrgUnit u where u.id in :ids")
    List<RefRow> refsByIdIn(@Param("ids") Collection<UUID> ids);

    interface RefRow {
        UUID getId();

        Code getCode();

        String getName();
    }

    /** An org unit and everything beneath it, with its depth below the root (the root is 0). */
    @Query(value = """
            WITH RECURSIVE down(id, depth) AS (
                SELECT u.id, 0 FROM organization.org_unit u WHERE u.id = :id
                UNION
                SELECT c.id, d.depth + 1 FROM organization.org_unit c JOIN down d ON c.parent_org_unit_id = d.id
                WHERE d.depth < 32)
            SELECT id AS id, depth AS depth FROM down
            """, nativeQuery = true)
    List<DepthRow> subtreeOf(@Param("id") UUID id);

    /** The number of org units from this one up to the top of its tree, itself included. */
    @Query(value = """
            WITH RECURSIVE up(id, parent_id, depth) AS (
                SELECT u.id, u.parent_org_unit_id, 1 FROM organization.org_unit u WHERE u.id = :id
                UNION
                SELECT p.id, p.parent_org_unit_id, up.depth + 1
                FROM organization.org_unit p JOIN up ON p.id = up.parent_id WHERE up.depth < 33)
            SELECT coalesce(max(depth), 0) FROM up
            """, nativeQuery = true)
    int depthOf(@Param("id") UUID id);

    /** The org unit's ancestors, nearest first, for the authorization engine. */
    @Query(value = """
            WITH RECURSIVE up(id, parent_id, depth) AS (
                SELECT u.id, u.parent_org_unit_id, 0 FROM organization.org_unit u WHERE u.id = :id
                UNION
                SELECT p.id, p.parent_org_unit_id, up.depth + 1
                FROM organization.org_unit p JOIN up ON p.id = up.parent_id WHERE up.depth < 32)
            SELECT id FROM up WHERE id <> :id ORDER BY depth
            """, nativeQuery = true)
    List<UUID> ancestorsOf(@Param("id") UUID id);

    /**
     * Each of these org units and all of its ancestors, as one distinct set - the chain above a set of places,
     * for the visibility rule (core plan 29). Depth-capped like every recursive read here.
     */
    @Query(value = """
            WITH RECURSIVE up(id, parent_id, depth) AS (
                SELECT u.id, u.parent_org_unit_id, 0 FROM organization.org_unit u WHERE u.id IN (:ids)
                UNION
                SELECT p.id, p.parent_org_unit_id, up.depth + 1
                FROM organization.org_unit p JOIN up ON p.id = up.parent_id WHERE up.depth < 32)
            SELECT DISTINCT id FROM up
            """, nativeQuery = true)
    List<UUID> chainOfAny(@Param("ids") Collection<UUID> ids);

    interface DepthRow {
        UUID getId();

        int getDepth();
    }
}
