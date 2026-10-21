package com.oakebase.accounting.api.type;

/**
 * A well-known posting hook an automated flow resolves — "the AR control account for this org",
 * "where a depreciation run posts". Published, because {@code LedgerQuery.accountFor(orgId, role)}
 * is how {@code purchasing}/{@code sales}/the future {@code fixed-assets} module find where to
 * post without hard-coding an account code.
 *
 * <p>Most accounts have <em>no</em> role — per-founder capital accounts, specific expense lines,
 * anything the business adds is a plain account. This enum is only the set of hooks the code
 * posts to automatically. It must stay in lockstep with {@code V10__accounting.sql}'s
 * {@code account_role_valid} CHECK; adding a value means updating both.
 */
public enum AccountRole {

    // operational — purchasing / sales / inventory postings
    AR_CONTROL,
    AP_CONTROL,
    INVENTORY,
    GRNI,
    COGS,
    SALES_REVENUE,
    VAT_INPUT,
    VAT_OUTPUT,
    BANK,
    CASH,
    INVENTORY_GAIN,
    INVENTORY_LOSS,

    // equity / owner
    SHARE_CAPITAL,
    SHARE_PREMIUM,
    RETAINED_EARNINGS,
    CURRENT_YEAR_EARNINGS,
    DRAWINGS,
    SHAREHOLDER_LOAN,
    OPENING_BALANCE_EQUITY,

    // fixed assets — the future fixed-assets module's depreciation run posts here
    FIXED_ASSETS,
    ACCUM_DEPRECIATION,
    DEPRECIATION_EXPENSE;

    private static final java.util.Set<AccountRole> CONTROL =
            java.util.EnumSet.of(AR_CONTROL, AP_CONTROL, INVENTORY, GRNI, VAT_INPUT, VAT_OUTPUT);

    /**
     * The kind of account this role must live on: a posting rule for a role is refused an account of any other type (core
     * plan 43, X1), so "sales revenue" can never be redirected to a bank account. Matches the standard chart; a test
     * compares them.
     */
    public AccountType expectedType() {
        return switch (this) {
            case AR_CONTROL, INVENTORY, VAT_INPUT, BANK, CASH, FIXED_ASSETS, ACCUM_DEPRECIATION -> AccountType.ASSET;
            case AP_CONTROL, GRNI, VAT_OUTPUT, SHAREHOLDER_LOAN -> AccountType.LIABILITY;
            case SHARE_CAPITAL, SHARE_PREMIUM, RETAINED_EARNINGS, CURRENT_YEAR_EARNINGS, DRAWINGS,
                 OPENING_BALANCE_EQUITY -> AccountType.EQUITY;
            case SALES_REVENUE, INVENTORY_GAIN -> AccountType.INCOME;
            case COGS, INVENTORY_LOSS, DEPRECIATION_EXPENSE -> AccountType.EXPENSE;
        };
    }

    /**
     * Whether an account with this role is a control account: one whose balance is the sum of a sub-ledger (receivables
     * and payables by party, stock by item, tax by invoice) and so may be posted to only by the flow that owns it
     * (core plan 43, X0). Such an account is {@link PostingRestriction#SYSTEM_ONLY}.
     *
     * <p>The database applies the same list in {@code keep_control_accounts_system_only()} (V10); a test inserts every
     * role and compares the two.
     */
    public boolean isControl() {
        return CONTROL.contains(this);
    }
}
