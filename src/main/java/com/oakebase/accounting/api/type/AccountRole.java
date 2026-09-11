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
    DEPRECIATION_EXPENSE
}
