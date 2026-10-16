package com.oakebase.inventory.api.view;

import java.util.UUID;

/**
 * What an instant transfer ({@code POST /inventory/transfers}) answers: the sender's outbound
 * movement, the receiver's inbound movement, and the numbered transfer document behind them (core
 * plan 23c). A record rather than a {@code List} so the shape is a real type the idempotency guard
 * can deserialise a replayed response into, and so a reader does not have to know that index 0 is
 * the outbound leg. The goods travelled through the in-transit location, so the ledger holds two
 * more movements than these two; {@code transferId} finds them all.
 */
public record TransferResultView(StockMovementView out, StockMovementView in, UUID transferId, String transferNo) {
}
