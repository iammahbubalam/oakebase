package com.oakebase.inventory.internal.permission;

import com.oakebase.platform.api.security.Permission;

/**
 * What this module lets a role allow. Stock operations are checked at the <em>location</em> they
 * touch - {@code LOCATION} scope, with a grant at an org unit or the organization covering everything
 * beneath it ("this person may adjust stock at the Gulshan shop") — and
 * resolved indirectly through a product's organization for batch operations, which have no place of
 * their own.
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
    TRANSFER_REQUEST("INVENTORY.TRANSFER_REQUEST",
            "Ask for stock to be sent to a location. Checked at the receiving place."),
    TRANSFER_DISPATCH("INVENTORY.TRANSFER_DISPATCH",
            "Send stock out of a location, or refuse a request. Checked at the sending place."),
    TRANSFER_RECEIVE("INVENTORY.TRANSFER_RECEIVE",
            "Confirm stock that arrived at a location. Checked at the receiving place."),
    COUNT("INVENTORY.COUNT",
            "Open, fill in and cancel a stock count at a location. Posting a count also needs ADJUST, which is also "
                    + "what lets a person see the book quantity - without it a count is blind."),
    SETTINGS_MANAGE("INVENTORY.SETTINGS_MANAGE",
            "Change what inventory decides for a location - today whether it may go below zero. Checked at the "
                    + "location's container (its parent location, else its org unit, else the organization), "
                    + "not at the location itself: letting a store switch off its own stock control would "
                    + "defeat the control.");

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
