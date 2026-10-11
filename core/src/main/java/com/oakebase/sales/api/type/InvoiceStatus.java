package com.oakebase.sales.api.type;

/**
 * How much of a delivery has been billed (core plan 21f) — computed live from the invoice lines on
 * every read, never stored. {@code NOT_BILLABLE} is a delivery that was reversed, and the reversal
 * itself: neither half of a reversal pair may ever be invoiced.
 */
public enum InvoiceStatus {
    NOT_INVOICED,
    PARTIALLY_INVOICED,
    INVOICED,
    NOT_BILLABLE
}
