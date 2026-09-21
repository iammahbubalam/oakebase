package com.oakebase.sales.internal.service.command;

import java.math.BigDecimal;
import java.util.UUID;

/** @param quantity always in the product's base unit, positive — how much of this order line to
 *                  deliver. No UoM conversion here: {@code SalesOrderLine.orderedQuantity} is
 *                  already base-unit, and {@code inventory.ReservationService} deals only in base
 *                  units too, so there is nothing to convert between order and delivery. */
public record DeliveryLineCommand(UUID salesOrderLineId, BigDecimal quantity) {
}
