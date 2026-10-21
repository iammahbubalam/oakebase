package com.oakebase.accounting.internal.permission;

import com.oakebase.platform.api.security.Permission;

/**
 * What this module lets a role allow. Scope is {@code ORGANIZATION} — the chart of accounts and
 * the journal are org-level; {@code journal_line.location_id} and {@code org_unit_id} are reporting tags, not scopes.
 *
 * <p>{@code POST} and {@code CLOSE_PERIOD} are spec §12.1's own worked examples of what a
 * permission code looks like — this uses those exact names.
 */
public enum AccountingPermission implements Permission {

    READ("ACCOUNTING.READ",
            "View the chart of accounts, the fiscal calendar, journal entries and the trial balance."),
    MANAGE_ACCOUNTS("ACCOUNTING.MANAGE_ACCOUNTS",
            "Create, rename and archive accounts, set their roles, and create fiscal years."),
    POST("ACCOUNTING.POST",
            "Post a manual journal entry, and reverse one."),
    CLOSE_PERIOD("ACCOUNTING.CLOSE_PERIOD",
            "Close a fiscal period, and reopen a closed one."),
    CONTROL_ADJUST("ACCOUNTING.CONTROL_ADJUST",
            "Adjust a customer's receivable or a supplier's payable with a manual journal entry that names the party. "
                    + "Inventory, goods-received-not-invoiced and tax accounts can never be posted by hand.");

    private final String code;
    private final String description;

    AccountingPermission(String code, String description) {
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
