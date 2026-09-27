package com.oakebase.identity.internal.web.view;

import org.jspecify.annotations.Nullable;
import com.oakebase.identity.internal.domain.RoleAssignment;
import com.oakebase.platform.api.security.ScopeType;

import java.time.Instant;
import java.util.UUID;

/** One grant: this account holds this role, here. */
public record AssignmentView(UUID id, UUID accountId, UUID roleId, ScopeType scopeType,
                             UUID scopeId, @Nullable UUID grantedBy, Instant grantedAt) {

    public static AssignmentView of(RoleAssignment assignment) {
        return new AssignmentView(assignment.getId(), assignment.getAccountId(),
                assignment.getRoleId(), assignment.scope().type(), assignment.scope().id(),
                assignment.getGrantedBy(), assignment.getGrantedAt());
    }
}
