package com.oakebase.catalog.internal.permission;

import com.oakebase.platform.api.security.Permission;

/**
 * What this module lets a role allow.
 *
 * <p>All prefixed {@code CATALOG.} — the prefix names the module, not the entity, matching
 * {@code OrganizationPermission}: {@code CATALOG.PRODUCT_READ}, not {@code PRODUCT.READ}.
 * {@code PermissionCatalogTest} checks the prefix agrees with the declaring package.
 *
 * <p>Read and manage are separate for every entity — the same split {@code organization} already
 * uses, for the same reason: far more people need to see the product list than need to change one.
 */
public enum CatalogPermission implements Permission {

    CATEGORY_READ("CATALOG.CATEGORY_READ", "View categories within an organization."),
    CATEGORY_MANAGE("CATALOG.CATEGORY_MANAGE", "Create, rename and archive categories."),

    PRODUCT_READ("CATALOG.PRODUCT_READ", "View products within an organization."),
    PRODUCT_MANAGE("CATALOG.PRODUCT_MANAGE",
            "Create, edit and archive products, and manage their unit-of-measure conversions."),

    PRICE_READ("CATALOG.PRICE_READ", "View a product's current selling price."),
    PRICE_MANAGE("CATALOG.PRICE_MANAGE", "Set a product's current selling price."),

    /**
     * Global data — see {@link com.oakebase.catalog.internal.domain.Uom}. Checked at
     * the caller's own organization even though a unit isn't organization-scoped: confirmed with
     * the human, any organization admin holding this may add a unit every other organization then
     * sees too. Accepted, because a unit of measure isn't a sensitive per-organization fact the way
     * a price or a product is.
     */
    UOM_READ("CATALOG.UOM_READ", "View units of measure. Global — visible to every organization."),
    UOM_MANAGE("CATALOG.UOM_MANAGE",
            "Create and rename units of measure. Global: affects every organization."),

    /** Global for the same reason as {@code UOM_MANAGE} — see there. */
    TAX_CODE_READ("CATALOG.TAX_CODE_READ",
            "View tax codes and their rates. Global — visible to every organization."),
    TAX_CODE_MANAGE("CATALOG.TAX_CODE_MANAGE",
            "Create and rename tax codes. Global: affects every organization.");

    private final String code;
    private final String description;

    CatalogPermission(String code, String description) {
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
