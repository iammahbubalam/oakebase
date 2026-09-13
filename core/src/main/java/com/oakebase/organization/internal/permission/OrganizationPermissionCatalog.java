package com.oakebase.organization.internal.permission;

import com.oakebase.platform.api.security.Permission;
import com.oakebase.platform.api.security.PermissionCatalog;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;

/** One enum, one bean — the whole cost of a module declaring permissions. */
@Component
class OrganizationPermissionCatalog implements PermissionCatalog {

    @Override
    public Collection<? extends Permission> permissions() {
        return List.of(OrganizationPermission.values());
    }
}
