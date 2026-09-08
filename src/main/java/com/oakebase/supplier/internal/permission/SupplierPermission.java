package com.oakebase.supplier.internal.permission;

import com.oakebase.platform.api.security.Permission;

/**
 * What this module lets a role allow. Managing a supplier's addresses and contacts falls under
 * {@code SUPPLIER_MANAGE} — no permission per sub-resource, the same reasoning
 * {@code CatalogPermission.PRODUCT_MANAGE} uses for a product's unit-of-measure conversions.
 */
public enum SupplierPermission implements Permission {

    READ("SUPPLIER.READ",
            "View suppliers, their addresses and contacts, within an organization."),
    MANAGE("SUPPLIER.MANAGE",
            "Create, edit and archive suppliers, and manage their addresses and contacts.");

    private final String code;
    private final String description;

    SupplierPermission(String code, String description) {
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
