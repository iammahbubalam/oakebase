package com.oakebase.identity.internal.persistence;

import com.oakebase.identity.internal.domain.RoleAssignment;
import com.oakebase.platform.api.security.ScopeType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

/** Module-private. */
public interface RoleAssignmentRepository extends JpaRepository<RoleAssignment, UUID> {

    /**
     * The hot path: read on every authenticated request to build the caller's grants. Indexed on
     * {@code account_id} for exactly this.
     */
    List<RoleAssignment> findByAccountId(UUID accountId);

    /** Every assignment of these accounts - one query for a page (core plan 38). */
    List<RoleAssignment> findByAccountIdIn(java.util.Collection<UUID> accountIds);

    /** Guards archiving a role that people still hold. */
    boolean existsByRoleId(UUID roleId);

    boolean existsByAccountIdAndRoleIdAndScopeTypeAndScopeId(
            UUID accountId, UUID roleId, ScopeType scopeType, UUID scopeId);
}
