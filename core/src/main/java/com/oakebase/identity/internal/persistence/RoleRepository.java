package com.oakebase.identity.internal.persistence;

import com.oakebase.identity.internal.domain.Role;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Module-private. */
public interface RoleRepository extends JpaRepository<Role, UUID> {

    Optional<Role> findByCode(Code code);

    /** Uniqueness within one organization — an ordinary role's code may repeat across organizations. */
    boolean existsByCodeAndOrganizationId(Code code, UUID organizationId);

    /** Whether this role exists and belongs to this organization, without loading it. */
    boolean existsByIdAndOrganizationId(UUID id, UUID organizationId);

    /**
     * As above, scoped to one organization. A platform-wide role never appears here — reaching
     * {@code SUPER_ADMIN} goes through {@link #findByCode}, by its known seeded code, the same way
     * {@code BootstrapAdminService} already does.
     */
    @Query("""
            SELECT DISTINCT r FROM Role r LEFT JOIN FETCH r.permissionCodes
            WHERE r.status = :status AND r.organizationId = :organizationId ORDER BY r.code
            """)
    List<Role> findByStatusAndOrganizationWithPermissions(
            @Param("status") LifecycleStatus status,
            @Param("organizationId") UUID organizationId);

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
}
