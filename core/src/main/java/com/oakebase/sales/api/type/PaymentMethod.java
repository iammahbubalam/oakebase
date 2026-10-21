package com.oakebase.sales.api.type;

import com.oakebase.accounting.api.type.AccountRole;

/**
 * A deliberate small duplicate of {@code purchasing.api.type.PaymentMethod} — {@code sales} and
 * {@code purchasing} never reference each other (rule/no cycles), so this cannot be shared from
 * purchasing's own published type even though it's technically {@code api/}. Same accepted-
 * duplication tradeoff {@code CLAUDE.md} already documents for {@code customer}/{@code supplier}.
 *
 * <p>{@link #BANK_TRANSFER}, {@link #MOBILE_BANKING} and {@link #CHEQUE} all resolve to
 * {@code AccountRole.BANK} - a pooled ledger account per role unless a posting rule says otherwise,
 * mirrors {@code purchasing.api.type.PaymentMethod}'s own.
 */
public enum PaymentMethod {
    CASH,
    BANK_TRANSFER,
    MOBILE_BANKING,
    CHEQUE;

    /**
     * The account role a payment by this method is settled in: cash in {@code CASH}, everything else in {@code BANK}. A
     * posting rule can send one method or one place to a different account of that role (a till per shop, a wallet per
     * provider - core plan 43, X1c); with none, the one account mapped to the role is used.
     */
    public AccountRole settlementRole() {
        return this == CASH ? AccountRole.CASH : AccountRole.BANK;
    }
}
