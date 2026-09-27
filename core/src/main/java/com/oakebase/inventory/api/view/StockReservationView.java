package com.oakebase.inventory.api.view;

import org.jspecify.annotations.Nullable;
import com.oakebase.inventory.api.type.ReservationStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record StockReservationView(
        UUID id,
        UUID warehouseId,
        UUID productId,
        /* {@code null} for an untracked product's single balance row — the nil-uuid sentinel
         * never leaves this module, same convention as StockBalanceView/StockMovementView. */
        @Nullable UUID batchId,
        BigDecimal quantity,
        BigDecimal quantityConsumed,
        BigDecimal remaining,
        String sourceDocType,
        UUID sourceDocId,
        UUID sourceDocLineId,
        ReservationStatus status,
        Instant expiresAt,
        long version) {
}
