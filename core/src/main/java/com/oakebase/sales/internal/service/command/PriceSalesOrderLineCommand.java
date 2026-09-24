package com.oakebase.sales.internal.service.command;

import java.math.BigDecimal;
import java.util.UUID;

/** @param unitPrice per unit of the line's own {@code uomId}, as the customer is quoted (plan 16) */
public record PriceSalesOrderLineCommand(UUID salesOrderId, UUID lineId, BigDecimal unitPrice) {
}
