package com.oakebase.identity.internal.persistence;

import com.oakebase.identity.internal.domain.Role;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Module-private. */
public interface RoleRepository extends JpaRepository<Role, UUID> {

    /**
     * The platform-wide <strong>system</strong> role with this code - at most one, by the unique index on
     * system role codes. Deliberately not "any role with this code": an ordinary role's code may repeat across
     * organizations, so a lookup by code alone returns several rows (shared thread F-013).
     */
    @Query("SELECT r FROM Role r WHERE r.code = :code AND r.systemRole = true")
    Optional<Role> findSystemRoleByCode(@Param("code") Code code);

    /** Whether a system role uses this code - the question the reserved-code check actually asks. */
    boolean existsByCodeAndSystemRoleTrue(Code code);

    /** Uniqueness within one organization — an ordinary role's code may repeat across organizations. */
    boolean existsByCodeAndOrganizationId(Code code, UUID organizationId);

    /** Whether this role exists and belongs to this organization, without loading it. */
    boolean existsByIdAndOrganizationId(UUID id, UUID organizationId);


    /**
     * Loads roles <strong>with their permissions in one query</strong>.
     *
     * <p>{@code findAllById} looks like one query and is not: {@code permissionCodes} is an eager
     * {@code @ElementCollection}, so Hibernate issues a further select per role to populate it.
     * Measured at four queries for one role and thirteen for ten — a textbook N+1, and this runs on
     * every authenticated request, so the cost is multiplied by the entire traffic of the system.
     *
     * <p>{@code ResolverQueryCountIT} asserts the count does not grow with role count, which is the
     * only way this stays fixed: the difference is invisible on a developer's two-role account.
     */
    @Query("SELECT DISTINCT r FROM Role r LEFT JOIN FETCH r.permissionCodes WHERE r.id IN :ids")
    List<Role> findAllWithPermissions(@Param("ids") Collection<UUID> ids);

    /**
     * One page of one organization's role ids by (code, id) — core plan 18. A platform-wide role
     * never appears here: reaching {@code SUPER_ADMIN} goes through {@link #findSystemRoleByCode}, by its
     * known seeded code, the way {@code BootstrapAdminService} does. Ids only: paging a fetch join
     * would page in memory, so the caller loads the page with {@link #findAllWithPermissions}.
     */
    @Query("""
            SELECT r.id FROM Role r WHERE r.status = :status AND r.organizationId = :organizationId
              AND (:afterCode IS NULL OR r.code > :afterCode OR (r.code = :afterCode AND r.id > :afterId))
            ORDER BY r.code, r.id""")
    List<UUID> pageIds(@Param("status") LifecycleStatus status, @Param("organizationId") UUID organizationId,
                       @Param("afterCode") Code afterCode, @Param("afterId") UUID afterId, Limit limit);
}
