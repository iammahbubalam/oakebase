package com.oakebase.inventory.api.view;

import com.oakebase.inventory.api.type.AdjustmentReason;
import com.oakebase.inventory.api.type.MovementType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record StockMovementView(
        UUID id,
        UUID warehouseId,
        UUID productId,
        /** {@code null} for an untracked product — the nil-uuid sentinel never leaves this module. */
        UUID batchId,
        BigDecimal quantity,
        BigDecimal unitCost,
        BigDecimal totalCost,
        MovementType movementType,
        AdjustmentReason reasonCode,
        String reasonDetail,
        String sourceDocType,
        UUID sourceDocId,
        Instant occurredAt,
        Instant createdAt,
        /** The principal who posted it, or {@code null} for a movement posted with no principal. */
        UUID createdBy) {
}
