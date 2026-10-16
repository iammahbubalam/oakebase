package com.oakebase.inventory.api.type;

/** A stock count is filled in as a {@link #DRAFT}, then posted (immutable) or cancelled (core plan 28). */
public enum StockCountStatus {
    DRAFT,
    POSTED,
    CANCELLED
}
