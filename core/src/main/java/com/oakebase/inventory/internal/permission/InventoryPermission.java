package com.oakebase.inventory.internal.permission;

import com.oakebase.platform.api.security.Permission;

/**
 * What this module lets a role allow. Scope is {@code WAREHOUSE} for stock operations — the
 * natural unit ("this person may adjust stock in warehouse X") — and resolved indirectly through
 * a product's organization for batch operations, which have no warehouse of their own.
 *
 * <p>{@code ADJUST} also covers batch create/block/activate — the same "managing a sub-resource
 * falls under the one permission that manages its parent" reasoning {@code catalog}/
 * {@code supplier}/{@code customer} already use. {@code ADJUST} is spec §12.1's own worked example
 * for what a permission code looks like; this is that exact name, not a coincidence.
 */
public enum InventoryPermission implements Permission {

    READ("INVENTORY.READ",
            "View stock balances and the movement ledger."),
    ADJUST("INVENTORY.ADJUST",
            "Post a manual stock adjustment (opening balance, wastage, damage, a recount), and "
                    + "create or change the status of a batch."),
    TRANSFER("INVENTORY.TRANSFER",
            "Move stock from one warehouse to another. Checked at both warehouses.");

    private final String code;
    private final String description;

    InventoryPermission(String code, String description) {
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
