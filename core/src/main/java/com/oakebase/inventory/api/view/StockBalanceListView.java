package com.oakebase.inventory.api.view;

import com.oakebase.organization.api.view.LocationRef;
import com.oakebase.shared.Code;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * A row of the stock-on-hand list ({@code GET /inventory/balances}): one product's (or one batch's)
 * balance at a location (a location), with the product's current code and name for display (core plan 19d).
 * Separate from {@link StockBalanceView}, which other modules read inside their own transactions,
 * so only the list pays for names — once per page.
 *
 * @param location the location's current id, code and name, so the screen need not look it up (core plan 29)
 */
public record StockBalanceListView(
        UUID locationId,
        LocationRef location,
        UUID productId,
        Code productCode,
        String productName,
        /* The unit every quantity on this row is held in (core plan 34, F-010). */
        UUID baseUomId,
        Code baseUomCode,
        /* {@code null} for an untracked product's single balance row. */
        @Nullable UUID batchId,
        BigDecimal quantityOnHand,
        BigDecimal quantityReserved,
        BigDecimal avgUnitCost,
        @Nullable BigDecimal totalValue,
        long version) {
}
