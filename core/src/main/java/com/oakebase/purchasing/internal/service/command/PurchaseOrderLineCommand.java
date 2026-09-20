package com.oakebase.purchasing.internal.service.command;

import java.math.BigDecimal;
import java.util.UUID;

/** @param quantity in {@code uomId}'s unit — converted to the product's base unit by the service. */
public record PurchaseOrderLineCommand(
        UUID productId, UUID uomId, BigDecimal quantity, BigDecimal unitCost, UUID taxCodeId) {
}
