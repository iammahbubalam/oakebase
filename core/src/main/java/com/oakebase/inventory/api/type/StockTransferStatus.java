package com.oakebase.inventory.api.type;

/**
 * Where a stock transfer is. {@code REQUESTED} is only an ask — no stock has moved; {@code DISPATCHED}
 * means it left the sender and sits in the in-transit location; {@code RECEIVED}, {@code REJECTED}
 * and {@code CANCELLED} are final.
 */
public enum StockTransferStatus {
    REQUESTED,
    DISPATCHED,
    RECEIVED,
    REJECTED,
    CANCELLED
}
