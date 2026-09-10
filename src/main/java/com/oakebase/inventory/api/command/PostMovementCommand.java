package com.oakebase.inventory.api.command;

import com.oakebase.inventory.api.type.MovementType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * What {@code purchasing}/{@code sales} hand {@code StockLedger.post} once they exist. Published,
 * because it is the parameter type of a published method — a caller outside this module
 * constructs one directly.
 *
 * @param movementType must be {@link MovementType#RECEIPT} or {@link MovementType#ISSUE} — the
 *                      only two types this contract accepts; every other type is posted internally.
 * @param quantity      signed to match {@code movementType}: positive for RECEIPT, negative for ISSUE.
 * @param unitCost      the price paid, for a RECEIPT. Ignored for an ISSUE — issues are valued at
 *                      the current moving average, which this module already knows; a caller has
 *                      no correct value to supply for it.
 * @param batchId       {@code null} for an untracked product.
 */
public record PostMovementCommand(
        UUID warehouseId,
        UUID productId,
        UUID batchId,
        BigDecimal quantity,
        BigDecimal unitCost,
        MovementType movementType,
        String sourceDocType,
        UUID sourceDocId,
        Instant occurredAt) {
}
