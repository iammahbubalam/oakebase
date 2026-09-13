package com.oakebase.inventory.internal.service.command;

import com.oakebase.inventory.api.type.AdjustmentReason;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * @param quantity signed — positive posts ADJUSTMENT_IN, negative posts ADJUSTMENT_OUT.
 * @param unitCost only used when {@code quantity} is positive: the price this receipt actually
 *                 cost, folded into the moving average. Ignored when {@code quantity} is negative —
 *                 an issue is valued at the balance's current average, which this module already
 *                 knows and the caller has no correct way to supply.
 * @param batchId  {@code null} for an untracked product.
 */
public record AdjustStockCommand(
        UUID warehouseId,
        UUID productId,
        UUID batchId,
        BigDecimal quantity,
        BigDecimal unitCost,
        AdjustmentReason reasonCode,
        String reasonDetail,
        Instant occurredAt) {
}
