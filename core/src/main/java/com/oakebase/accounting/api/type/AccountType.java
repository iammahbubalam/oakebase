package com.oakebase.accounting.api.type;

/**
 * The five roots of any chart of accounts. Published — {@code AccountView} carries it, and a
 * report groups by it.
 */
public enum AccountType {

    ASSET(NormalBalance.DEBIT),
    LIABILITY(NormalBalance.CREDIT),
    EQUITY(NormalBalance.CREDIT),
    INCOME(NormalBalance.CREDIT),
    EXPENSE(NormalBalance.DEBIT);

    private final NormalBalance defaultNormalBalance;

    AccountType(NormalBalance defaultNormalBalance) {
        this.defaultNormalBalance = defaultNormalBalance;
    }

    /**
     * The side this type normally sits on. An account may override it — a contra account
     * (Accumulated Depreciation under ASSET, Drawings under EQUITY) deliberately carries the
     * opposite — so this is a default, not a constraint.
     */
    public NormalBalance defaultNormalBalance() {
        return defaultNormalBalance;
    }
}
