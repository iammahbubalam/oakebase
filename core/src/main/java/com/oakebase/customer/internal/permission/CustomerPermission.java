package com.oakebase.customer.internal.permission;

import com.oakebase.platform.api.security.Permission;

/**
 * What this module lets a role allow. Managing a customer's addresses, contacts, interactions and
 * stage all fall under {@code MANAGE} — no permission per sub-resource, same reasoning
 * {@code SupplierPermission.MANAGE} uses.
 */
public enum CustomerPermission implements Permission {

    READ("CUSTOMER.READ",
            "View customers, their addresses, contacts and interaction history, within an "
                    + "organization."),
    MANAGE("CUSTOMER.MANAGE",
            "Create, edit and archive customers; change their pipeline stage; manage their "
                    + "addresses, contacts and interaction log."),
    LOCATE("CUSTOMER.LOCATE",
            "Set or clear the map location of an existing customer address - what a delivery man or a field "
                    + "rep needs to correct a pin, without being able to edit, archive or re-stage customers. "
                    + "Used together with CUSTOMER.READ (a customer you cannot see cannot be located); "
                    + "CUSTOMER.MANAGE also allows it.");

    private final String code;
    private final String description;

    CustomerPermission(String code, String description) {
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
