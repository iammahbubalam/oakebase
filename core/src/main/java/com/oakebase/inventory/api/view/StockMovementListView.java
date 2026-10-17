package com.oakebase.inventory.api.view;

import com.oakebase.inventory.api.type.AdjustmentReason;
import com.oakebase.inventory.api.type.MovementType;
import com.oakebase.organization.api.view.LocationRef;
import com.oakebase.shared.Code;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * A row of the stock-movement list ({@code GET /inventory/movements}): {@link StockMovementView}'s
 * fields plus the product's current code and name, for display (core plan 19b). A separate record so
 * the view {@code StockLedger} returns inside every posting transaction stays free of a catalog
 * lookup; only the list pays for names, once per page.
 */
public record StockMovementListView(
        UUID id,
        UUID locationId,
        /* The location's current id, code and name, so the screen need not look it up (core plan 29). */
        LocationRef location,
        @Nullable UUID orgUnitId,
        UUID productId,
        Code productCode,
        String productName,
        @Nullable UUID batchId,
        BigDecimal quantity,
        BigDecimal unitCost,
        @Nullable BigDecimal totalCost,
        MovementType movementType,
        @Nullable AdjustmentReason reasonCode,
        @Nullable String reasonDetail,
        String sourceDocType,
        UUID sourceDocId,
        Instant occurredAt,
        Instant createdAt,
        @Nullable UUID createdBy) {

    public static StockMovementListView of(StockMovementView movement, LocationRef location, Code productCode,
                                           String productName) {
        return new StockMovementListView(movement.id(), movement.locationId(), location, movement.orgUnitId(), movement.productId(), productCode,
                productName, movement.batchId(), movement.quantity(), movement.unitCost(), movement.totalCost(),
                movement.movementType(), movement.reasonCode(), movement.reasonDetail(), movement.sourceDocType(),
                movement.sourceDocId(), movement.occurredAt(), movement.createdAt(), movement.createdBy());
    }
}
