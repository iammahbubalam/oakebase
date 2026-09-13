package com.oakebase.organization.internal.permission;

import com.oakebase.platform.api.security.Permission;

/**
 * What this module lets a role allow.
 *
 * <p>All prefixed {@code ORGANIZATION.} because the prefix names the <em>module</em> that declares
 * the permission, not the entity it acts on — {@code PermissionCatalogTest} checks the two agree,
 * and a code prefixed {@code BRANCH.} would sit in another module's section of the catalog and read
 * as that module's capability.
 *
 * <p>Read and manage are separate for every entity. Almost everyone needs to see the branch list;
 * very few should be able to rename one, and nobody should get the second because they needed the
 * first.
 */
public enum OrganizationPermission implements Permission {

    READ("ORGANIZATION.READ",
            "View organizations — their name, currency, timezone and status."),
    MANAGE("ORGANIZATION.MANAGE",
            "Create, rename and archive organizations. In a single-tenant deployment this is an "
                    + "owner-level act and is normally held by nobody else."),

    BRANCH_READ("ORGANIZATION.BRANCH_READ",
            "View branches within an organization."),
    BRANCH_MANAGE("ORGANIZATION.BRANCH_MANAGE",
            "Create, rename and archive branches."),

    WAREHOUSE_READ("ORGANIZATION.WAREHOUSE_READ",
            "View warehouses within an organization."),
    WAREHOUSE_MANAGE("ORGANIZATION.WAREHOUSE_MANAGE",
            "Create, rename and archive warehouses, and set whether one permits negative stock.");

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
