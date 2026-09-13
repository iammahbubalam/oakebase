package com.oakebase.inventory.internal.service.command;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** @param quantity always positive — the amount moved. */
public record TransferStockCommand(
        UUID productId,
        UUID batchId,
        BigDecimal quantity,
        UUID fromWarehouseId,
        UUID toWarehouseId,
        Instant occurredAt) {
}
