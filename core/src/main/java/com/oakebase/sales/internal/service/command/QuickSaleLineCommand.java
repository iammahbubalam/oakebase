package com.oakebase.sales.internal.service.command;

import java.math.BigDecimal;
import java.util.UUID;

/** @param quantity in {@code uomId}'s unit — converted to the product's base unit by
 *                  {@code SalesOrderService.doCreate}, same as {@code SalesOrderLineCommand}. */
public record QuickSaleLineCommand(UUID productId, UUID uomId, BigDecimal quantity, BigDecimal unitPrice) {
}
