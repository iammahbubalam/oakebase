package com.oakebase.inventory.api.view;

import com.oakebase.shared.Code;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * A row of the stock-on-hand list ({@code GET /inventory/balances}): one product's (or one batch's)
 * balance in a warehouse, with the product's current code and name for display (core plan 19d).
 * Separate from {@link StockBalanceView}, which other modules read inside their own transactions,
 * so only the list pays for names — once per page.
 */
public record StockBalanceListView(
        UUID warehouseId,
        UUID productId,
        Code productCode,
        String productName,
        /* {@code null} for an untracked product's single balance row. */
        @Nullable UUID batchId,
        BigDecimal quantityOnHand,
        BigDecimal quantityReserved,
        BigDecimal avgUnitCost,
        @Nullable BigDecimal totalValue,
        long version) {
}
