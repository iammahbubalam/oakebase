package com.oakebase.inventory.api.view;

import org.jspecify.annotations.Nullable;
import com.oakebase.inventory.api.type.AdjustmentReason;
import com.oakebase.inventory.api.type.MovementType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record StockMovementView(
        UUID id,
        UUID locationId,
        /* The org unit that answered for the location when this was posted; {@code null} if it had none. */
        @Nullable UUID orgUnitId,
        UUID productId,
        /* {@code null} for an untracked product — the nil-uuid sentinel never leaves this module. */
        @Nullable UUID batchId,
        BigDecimal quantity,
        BigDecimal unitCost,
        @Nullable BigDecimal totalCost,
        MovementType movementType,
        @Nullable AdjustmentReason reasonCode,
        @Nullable String reasonDetail,
        String sourceDocType,
        UUID sourceDocId,
        Instant occurredAt,
        Instant createdAt,
        /* The principal who posted it, or {@code null} for a movement posted with no principal. */
        @Nullable UUID createdBy) {
}
