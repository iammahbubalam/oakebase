package com.oakebase.organization.internal.permission;

import com.oakebase.platform.api.security.Permission;

/**
 * What this module lets a role allow.
 *
 * <p>All prefixed {@code ORGANIZATION.} because the prefix names the <em>module</em> that declares
 * the permission, not the entity it acts on — {@code PermissionCatalogTest} checks the two agree,
 * and a code prefixed {@code LOCATION.} would sit in another module's section of the catalog and read
 * as that module's capability.
 *
 * <p>Read and manage are separate for every entity. Almost everyone needs to see the location list;
 * very few should be able to rename one, and nobody should get the second because they needed the
 * first.
 */
public enum OrganizationPermission implements Permission {

    READ("ORGANIZATION.READ",
            "View organizations — their name, currency, timezone and status."),
    MANAGE("ORGANIZATION.MANAGE",
            "Create, rename and archive organizations. In a single-tenant deployment this is an "
                    + "owner-level act and is normally held by nobody else."),

    LOCATION_READ("ORGANIZATION.LOCATION_READ",
            "View locations - stores, warehouses, factories, offices - within an organization."),
    LOCATION_MANAGE("ORGANIZATION.LOCATION_MANAGE",
            "Edit a location's name and contact details. Creating, moving, retyping, switching capabilities "
                    + "on and archiving a location is checked at the location's container (its parent location, "
                    + "else its org unit, else the organization), not at the location itself."),

    ORG_UNIT_READ("ORGANIZATION.ORG_UNIT_READ",
            "View org units - regions, areas, departments - within an organization."),
    ORG_UNIT_MANAGE("ORGANIZATION.ORG_UNIT_MANAGE",
            "Create, rename, move and archive org units. Checked at the org unit's parent, else the organization."),

    LOCATION_TYPE_MANAGE("ORGANIZATION.LOCATION_TYPE_MANAGE",
            "Create, rename and archive this company's own location types and set their default capabilities. "
                    + "System types are shared and cannot be changed.");

    private final String code;
    private final String description;

    OrganizationPermission(String code, String description) {
        this.code = code;
        this.description = description;
    }

    @Override
    public String code() {
        return code;
    }

    @Override
    public String description() {
        return description;
    }
}
