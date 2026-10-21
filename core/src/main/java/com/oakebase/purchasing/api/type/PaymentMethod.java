package com.oakebase.purchasing.api.type;

import com.oakebase.accounting.api.type.AccountRole;

/**
 * How a {@code SupplierPayment}/{@code DirectPurchase} was actually settled — the exact vocabulary
 * {@code supplier.api.type.PreferredPaymentMethod} already ships, not a narrower {@code BANK}/
 * {@code CASH}-only subset. Plan 12's design review proved the narrower vocabulary cannot record a
 * bKash/Nagad payment, the primary channel for many individual suppliers in this market.
 *
 * <p>Records what happened; the ledger account it resolves to is a separate, narrower decision —
 * see {@code RequiredAccounts} — {@link #BANK_TRANSFER}, {@link #MOBILE_BANKING} and
 * {@link #CHEQUE} all resolve to the {@code BANK} account role, {@link #CASH} to
 * {@code CASH}: one pooled ledger account per role unless a posting rule says otherwise, never a silent
 * mismatch between what a document says and what the books say.
 */
public enum PaymentMethod {
    CASH,
    BANK_TRANSFER,
    MOBILE_BANKING,
    CHEQUE;

    /**
     * The account role a payment by this method is settled in: cash in {@code CASH}, everything else in {@code BANK}. A
     * posting rule can send one method to a different account of that role (a wallet per provider, a bank account per
     * channel - core plan 43, X1c); with none, the one account mapped to the role is used.
     */
    public AccountRole settlementRole() {
        return this == CASH ? AccountRole.CASH : AccountRole.BANK;
    }
}
