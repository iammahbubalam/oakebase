package com.oakebase.sales.api.type;

/**
 * How much of a receivable document has been collected (plan 14, mirrors
 * {@code purchasing.api.type.PaymentStatus} exactly) — computed live from
 * {@code accounting.payment_allocation} on every read, never stored.
 */
public enum PaymentStatus {
    UNPAID,
    PARTIALLY_PAID,
    PAID
}
