package com.oakebase.purchasing.api.type;

/**
 * How much of a payable document has been settled (plan 13) — computed live from
 * {@code accounting.allocation} on every read, never stored.
 */
public enum PaymentStatus {
    UNPAID,
    PARTIALLY_PAID,
    PAID
}
