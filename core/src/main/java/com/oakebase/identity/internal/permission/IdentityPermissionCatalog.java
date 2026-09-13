package com.oakebase.identity.internal.permission;

import com.oakebase.platform.api.security.Permission;
import com.oakebase.platform.api.security.PermissionCatalog;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;

/**
 * Publishes this module's permissions to whoever is collecting them.
 *
 * <p>The whole cost of a new module's permissions: one enum and one of these. Nothing in the
 * authorization engine changes, and {@code identity} could not import the enum even if it wanted
 * to — the boundary test forbids it.
 */
@Component
class IdentityPermissionCatalog implements PermissionCatalog {

    @Override
    public Collection<? extends Permission> permissions() {
        return List.of(IdentityPermission.values());
    }
}
