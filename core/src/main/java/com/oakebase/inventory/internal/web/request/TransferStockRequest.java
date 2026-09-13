package com.oakebase.inventory.internal.web.request;

import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** {@code occurredAt} is not defaulted here — see {@link AdjustStockRequest}. */
public record TransferStockRequest(
        @NotNull UUID productId,
        UUID batchId,
        @NotNull BigDecimal quantity,
        @NotNull UUID fromWarehouseId,
        @NotNull UUID toWarehouseId,
        Instant occurredAt) {
}
