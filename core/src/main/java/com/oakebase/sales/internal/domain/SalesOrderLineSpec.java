package com.oakebase.sales.internal.domain;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * One line to build into a new {@link SalesOrder} — {@code orderedQuantity} already in the
 * product's base unit (the service converts before calling {@link SalesOrder#record}, via
 * {@code UomConverter.convert}; {@code uomId} is kept only for display on the line itself).
 * {@code unitPrice} is always caller-supplied — {@code catalog.PriceQuery} publishes one flat price
 * per product with no customer/quantity tiers, so there is nothing meaningful to default from yet
 * (plan 14's own confirmed decision, mirrors {@code purchasing}'s own PO-line {@code unitCost}).
 *
 * <p>{@code enteredQuantity}/{@code enteredUnitPrice} are the quote exactly as placed, in
 * {@code uomId}, before conversion — the numbers every amount on the line is priced from (plan 15).
 */
public record SalesOrderLineSpec(
        UUID productId, UUID uomId, BigDecimal orderedQuantity, BigDecimal unitPrice,
        BigDecimal enteredQuantity, BigDecimal enteredUnitPrice) {
}
