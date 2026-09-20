package com.oakebase.purchasing.api.type;

/**
 * The only document in this module with a draft/approval lifecycle (spec §10.1's own diagram draws
 * exactly one {@code DRAFT -> APPROVED} note, over the PO — plan 12's "Why"). {@code GoodsReceipt}/
 * {@code SupplierInvoice}/{@code SupplierPayment}/{@code DirectPurchase} are each created-and-posted
 * in one transaction and carry no status of their own.
 */
public enum PurchaseOrderStatus {

    DRAFT,
    APPROVED,
    PARTIALLY_RECEIVED,
    RECEIVED,
    /** No more is expected against this PO — distinct from {@link #CANCELLED}: goods genuinely
     *  arrived, this just stops counting the shortfall as still-open forever. Reachable only from
     *  {@link #PARTIALLY_RECEIVED}. */
    CLOSED,
    CANCELLED
}
