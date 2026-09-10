package com.oakebase.inventory.internal.web.request;

import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record TransferStockRequest(
        @NotNull UUID productId,
        UUID batchId,
        @NotNull BigDecimal quantity,
        @NotNull UUID fromWarehouseId,
        @NotNull UUID toWarehouseId,
        Instant occurredAt) {

    public Instant occurredAtOrNow() {
        return occurredAt == null ? Instant.now() : occurredAt;
    }
}
