package com.oakebase.sales.internal.service.command;

import java.math.BigDecimal;
import java.util.UUID;

/** @param quantity in {@code uomId}'s unit — converted to the product's base unit by the service. */
public record SalesOrderLineCommand(
        UUID productId, UUID uomId, BigDecimal quantity, BigDecimal unitPrice) {
}
