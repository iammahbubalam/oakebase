package com.oakebase.identity.internal.web.view;

import org.jspecify.annotations.Nullable;
import com.oakebase.identity.internal.domain.Role;
import com.oakebase.shared.LifecycleStatus;

import java.util.Set;
import java.util.UUID;

/** @param systemRole assignable, never editable — the client greys out the edit control */
public record RoleView(UUID id, String code, String name, @Nullable String description,
                       boolean systemRole, LifecycleStatus status, Set<String> permissions,
                       long version) {

    public static RoleView of(Role role) {
        return new RoleView(role.getId(), role.getCode().value(), role.getName(),
                role.getDescription(), role.isSystemRole(), role.getStatus(),
                role.getPermissionCodes(), role.getVersion());
    }
}
