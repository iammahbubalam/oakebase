package com.oakebase.purchasing.api.type;

/**
 * How much of a goods receipt has been billed (core plan 21f) — computed live from the invoice lines on
 * every read, never stored. {@code NOT_BILLABLE} is a goods receipt that was reversed, and the reversal
 * itself: neither half of a reversal pair may ever be invoiced.
 */
public enum InvoiceStatus {
    NOT_INVOICED,
    PARTIALLY_INVOICED,
    INVOICED,
    NOT_BILLABLE
}
