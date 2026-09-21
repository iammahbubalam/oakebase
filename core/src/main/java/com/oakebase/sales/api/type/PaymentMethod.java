package com.oakebase.sales.api.type;

/**
 * A deliberate small duplicate of {@code purchasing.api.type.PaymentMethod} — {@code sales} and
 * {@code purchasing} never reference each other (rule/no cycles), so this cannot be shared from
 * purchasing's own published type even though it's technically {@code api/}. Same accepted-
 * duplication tradeoff {@code CLAUDE.md} already documents for {@code customer}/{@code supplier}.
 *
 * <p>{@link #BANK_TRANSFER}, {@link #MOBILE_BANKING} and {@link #CHEQUE} all resolve to
 * {@code AccountRole.BANK} in V1 — a stated simplification (one pooled ledger account per role),
 * mirrors {@code purchasing.api.type.PaymentMethod}'s own.
 */
public enum PaymentMethod {
    CASH,
    BANK_TRANSFER,
    MOBILE_BANKING,
    CHEQUE
}
