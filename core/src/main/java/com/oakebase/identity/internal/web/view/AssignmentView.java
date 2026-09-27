package com.oakebase.identity.internal.web.view;

import com.oakebase.identity.internal.domain.RoleAssignment;
import com.oakebase.identity.internal.service.RoleAssignmentService;
import com.oakebase.platform.api.security.ScopeType;
import com.oakebase.shared.Code;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.UUID;

/** One grant: this account holds this role, here. */
public record AssignmentView(UUID id, UUID accountId, UUID roleId, Code roleCode, String roleName,
                             ScopeType scopeType, UUID scopeId, Code scopeCode, String scopeName,
                             @Nullable UUID grantedBy, Instant grantedAt) {

    /** {@code roleCode}/{@code roleName} and {@code scopeCode}/{@code scopeName} are the current
     *  names, for display (core plan 19b). */
    public static AssignmentView of(RoleAssignmentService.DescribedAssignment described) {
        RoleAssignment assignment = described.assignment();
        return new AssignmentView(assignment.getId(), assignment.getAccountId(), assignment.getRoleId(),
                described.roleCode(), described.roleName(), assignment.scope().type(), assignment.scope().id(),
                described.scopeCode(), described.scopeName(), assignment.getGrantedBy(), assignment.getGrantedAt());
    }
}
