package com.oakebase.inventory.internal.web.request;

import com.oakebase.inventory.api.type.AdjustmentReason;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * @param countedQuantity omit while the item has not been counted; send {@code 0} to say "none found"
 * @param unitCost        only needed for a gain on an item the books have no average cost for
 * @param reason          why a shortage happened (WASTAGE, EXPIRY, THEFT...); a recount when omitted
 */
public record StockCountLineRequest(
        @NotNull UUID productId,
        UUID batchId,
        @PositiveOrZero @Digits(integer = 13, fraction = 6) BigDecimal countedQuantity,
        @PositiveOrZero @Digits(integer = 15, fraction = 4) BigDecimal unitCost,
        AdjustmentReason reason) {
}
