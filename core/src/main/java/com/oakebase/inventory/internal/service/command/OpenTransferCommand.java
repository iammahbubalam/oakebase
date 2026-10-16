package com.oakebase.inventory.internal.service.command;

import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Ask for stock ({@code request}) or push it ({@code send}): which two locations, and what.
 * {@code occurredAt} is not defaulted by the controller — see {@code AdjustStockRequest}.
 */
public record OpenTransferCommand(
        UUID fromLocationId,
        UUID toLocationId,
        @Nullable Instant occurredAt,
        @Nullable String memo,
        List<Line> lines) {

    /** @param quantity positive, in the product's base unit */
    public record Line(UUID productId, @Nullable UUID batchId, BigDecimal quantity) {
    }
}
