package com.oakebase.inventory.api.view;

import org.jspecify.annotations.Nullable;
import java.math.BigDecimal;
import java.util.UUID;

public record StockBalanceView(
        UUID warehouseId,
        UUID productId,
        /* {@code null} for an untracked product's single balance row. */
        @Nullable UUID batchId,
        BigDecimal quantityOnHand,
        BigDecimal quantityReserved,
        BigDecimal avgUnitCost,
        @Nullable BigDecimal totalValue,
        long version) {
}
