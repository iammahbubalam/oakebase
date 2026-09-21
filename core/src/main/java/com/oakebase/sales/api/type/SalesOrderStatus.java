package com.oakebase.sales.api.type;

/**
 * The only document in this module with a draft/confirm lifecycle — the direct mirror of
 * {@code purchasing.PurchaseOrderStatus} (plan 14's own "Why"). {@code Delivery}/{@code SalesInvoice}/
 * {@code CustomerReceipt} are each created-and-posted in one transaction and carry no status of
 * their own. {@code QuickSaleService} drives a {@code SalesOrder} through this exact same lifecycle
 * in one transaction instead of a human calling each transition separately over days — there is no
 * separate "instant" status or document type.
 */
public enum SalesOrderStatus {

    DRAFT,
    CONFIRMED,
    PARTIALLY_DELIVERED,
    DELIVERED,
    /** No more is expected against this order — distinct from {@link #CANCELLED}: goods genuinely
     *  went out, this just stops counting the shortfall as still-open forever. Reachable only from
     *  {@link #PARTIALLY_DELIVERED}. */
    CLOSED,
    CANCELLED
}
