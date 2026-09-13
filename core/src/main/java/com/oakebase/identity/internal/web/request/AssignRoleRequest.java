package com.oakebase.identity.internal.web.request;

import com.oakebase.platform.api.security.ScopeType;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/** @param scopeType and {@code scopeId} together say <em>where</em> the role applies */
public record AssignRoleRequest(@NotNull UUID roleId, @NotNull ScopeType scopeType,
                                @NotNull UUID scopeId) {
}
