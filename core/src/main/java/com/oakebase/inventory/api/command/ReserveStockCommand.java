package com.oakebase.inventory.api.command;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * What {@code sales} hands {@link ReservationService#reserve} once it exists. Published, same
 * reasoning as {@link PostMovementCommand} — a caller outside this module constructs one directly.
 *
 * @param batchId    {@code null} triggers FEFO across every {@code ACTIVE} batch of the product
 *                   (skipping any whose {@code expires_on} falls before {@code expiresAt}); a
 *                   concrete id pins one batch and skips FEFO entirely.
 * @param quantity   how much to hold, in the product's base UoM. May be split across more than one
 *                   {@link com.oakebase.inventory.api.view.StockReservationView} row
 *                   when FEFO draws from more than one batch to cover it.
 * @param expiresAt  must be strictly in the future. The caller's own hold-duration policy — this
 *                   module invents no default.
 */
public record ReserveStockCommand(
        UUID warehouseId,
        UUID productId,
        UUID batchId,
        BigDecimal quantity,
        String sourceDocType,
        UUID sourceDocId,
        UUID sourceDocLineId,
        Instant expiresAt) {

    public ReserveStockCommand {
        Objects.requireNonNull(warehouseId, "warehouseId");
        Objects.requireNonNull(productId, "productId");
        Objects.requireNonNull(quantity, "quantity");
        Objects.requireNonNull(sourceDocType, "sourceDocType");
        Objects.requireNonNull(sourceDocId, "sourceDocId");
        Objects.requireNonNull(sourceDocLineId, "sourceDocLineId");
        Objects.requireNonNull(expiresAt, "expiresAt");
        if (quantity.signum() <= 0) {
            throw new IllegalArgumentException("quantity must be positive");
        }
    }
}
