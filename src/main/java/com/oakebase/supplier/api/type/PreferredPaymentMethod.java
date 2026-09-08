package com.oakebase.supplier.api.type;

/**
 * How this supplier is normally settled. Published: {@code purchasing}'s payment step (Phase 4)
 * reads it off {@code SupplierView} to decide how to record a payment.
 */
public enum PreferredPaymentMethod {
    CASH,
    BANK_TRANSFER,
    MOBILE_BANKING,
    CHEQUE
}
