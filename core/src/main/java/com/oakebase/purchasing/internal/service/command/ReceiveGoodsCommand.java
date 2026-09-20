package com.oakebase.purchasing.internal.service.command;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ReceiveGoodsCommand(
        UUID purchaseOrderId, UUID warehouseId, Instant occurredAt, String memo,
        List<GoodsReceiptLineCommand> lines) {
}
