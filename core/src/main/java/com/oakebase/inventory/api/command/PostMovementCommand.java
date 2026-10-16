package com.oakebase.inventory.api.command;

import com.oakebase.inventory.api.type.MovementType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * What {@code purchasing}/{@code sales} hand {@code StockLedger.post} once they exist. Published,
 * because it is the parameter type of a published method — a caller outside this module
 * constructs one directly, so its own compact constructor guards the inputs (guide §6.3): a
 * missing field must surface as a clear error, not a JDK NullPointerException three frames deep.
 *
 * @param movementType must be {@link MovementType#RECEIPT} or {@link MovementType#ISSUE} — the
 *                      only two types this contract accepts; every other type is posted internally.
 * @param quantity      signed to match {@code movementType}: positive for RECEIPT, negative for ISSUE.
 * @param unitCost      the price paid, for a RECEIPT. Ignored for an ISSUE — issues are valued at
 *                      the current moving average, which this module already knows; a caller has
 *                      no correct value to supply for it. Required for a RECEIPT.
 * @param batchId       {@code null} for an untracked product.
 * @param occurredAt    {@code null} means "now" — the service stamps it.
 * @param orgUnitId     the org unit to stamp on the movement, or {@code null} for whoever answers for the location
 *                      now. A <em>reversal</em> passes its original document's stamp, so a reversal posted after
 *                      a reorganization still lands in the unit the original did (core plan 25, rule 19).
 */
public record PostMovementCommand(
        UUID locationId,
        UUID productId,
        UUID batchId,
        BigDecimal quantity,
        BigDecimal unitCost,
        MovementType movementType,
        String sourceDocType,
        UUID sourceDocId,
        Instant occurredAt,
        UUID orgUnitId) {

    /** A movement stamped with whoever answers for the location now. */
    public PostMovementCommand(UUID locationId, UUID productId, UUID batchId, BigDecimal quantity,
                               BigDecimal unitCost, MovementType movementType, String sourceDocType,
                               UUID sourceDocId, Instant occurredAt) {
        this(locationId, productId, batchId, quantity, unitCost, movementType, sourceDocType, sourceDocId,
                occurredAt, null);
    }

    public PostMovementCommand {
        Objects.requireNonNull(locationId, "locationId");
        Objects.requireNonNull(productId, "productId");
        Objects.requireNonNull(quantity, "quantity");
        Objects.requireNonNull(movementType, "movementType");
        Objects.requireNonNull(sourceDocType, "sourceDocType");
        Objects.requireNonNull(sourceDocId, "sourceDocId");
        if (movementType == MovementType.RECEIPT && unitCost == null) {
            throw new IllegalArgumentException("unitCost is required for a RECEIPT");
        }
    }
}
