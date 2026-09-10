package com.oakebase.inventory.api.view;

import java.math.BigDecimal;
import java.util.UUID;

public record StockBalanceView(
        UUID warehouseId,
        UUID productId,
        /** {@code null} for an untracked product's single balance row. */
        UUID batchId,
        BigDecimal quantityOnHand,
        BigDecimal quantityReserved,
        BigDecimal avgUnitCost,
        BigDecimal totalValue,
        long version) {

    public BigDecimal available() {
        return quantityOnHand.subtract(quantityReserved);
    }
}
