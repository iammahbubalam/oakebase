package com.oakebase.purchasing.api.type;

/**
 * How a {@code SupplierPayment}/{@code DirectPurchase} was actually settled — the exact vocabulary
 * {@code supplier.api.type.PreferredPaymentMethod} already ships, not a narrower {@code BANK}/
 * {@code CASH}-only subset. Plan 12's design review proved the narrower vocabulary cannot record a
 * bKash/Nagad payment, the primary channel for many individual suppliers in this market.
 *
 * <p>Records what happened; the ledger account it resolves to is a separate, narrower decision —
 * see {@code PurchasingLedgerAccounts} — {@link #BANK_TRANSFER}, {@link #MOBILE_BANKING} and
 * {@link #CHEQUE} all resolve to the {@code BANK} account role in V1, {@link #CASH} to
 * {@code CASH}. A stated simplification (one pooled ledger account per role), not a silent
 * mismatch between what a document says and what the books say.
 */
public enum PaymentMethod {
    CASH,
    BANK_TRANSFER,
    MOBILE_BANKING,
    CHEQUE
}
