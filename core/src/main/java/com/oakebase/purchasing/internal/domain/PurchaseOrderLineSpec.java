package com.oakebase.purchasing.internal.domain;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * One line to build into a new {@link PurchaseOrder} — {@code orderedQuantity}/{@code unitCost}
 * already in the product's base unit (the service converts before calling
 * {@link PurchaseOrder#create}, via {@code UomConverter.convert}; {@code uomId} is kept only for
 * display on the line itself).
 */
public record PurchaseOrderLineSpec(
        UUID productId, UUID uomId, BigDecimal orderedQuantity, BigDecimal unitCost, UUID taxCodeId) {
}
