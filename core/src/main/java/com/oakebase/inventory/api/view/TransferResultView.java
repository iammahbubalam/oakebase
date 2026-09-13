package com.oakebase.inventory.api.view;

/**
 * The two movements a transfer posts, named. A record rather than a {@code List} so the shape is
 * a real type the idempotency guard can deserialise a replayed response into, and so a reader of
 * the response does not have to know that index 0 is the outbound leg.
 */
public record TransferResultView(StockMovementView out, StockMovementView in) {
}
