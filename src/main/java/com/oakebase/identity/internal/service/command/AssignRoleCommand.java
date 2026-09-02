package com.oakebase.identity.internal.service.command;

import com.oakebase.platform.api.security.ScopeRef;

import java.util.UUID;

/** Grant one role to one account, within one scope. */
public record AssignRoleCommand(UUID accountId, UUID roleId, ScopeRef scope) {
}
