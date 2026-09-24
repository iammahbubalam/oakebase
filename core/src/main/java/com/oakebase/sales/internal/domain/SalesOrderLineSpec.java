package com.oakebase.sales.internal.domain;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * One line to build into a new {@link SalesOrder} — {@code orderedQuantity} already in the
 * product's base unit (the service converts before calling {@link SalesOrder#record}, via
 * {@code UomConverter.convert}; {@code uomId} is kept only for display on the line itself).
 * {@code unitPrice} is the caller's, or the customer's/catalog price the service filled in (plan 16);
 * {@code unitPrice}/{@code enteredUnitPrice} are both null only for a draft prepared from a delivery
 * template, which is priced at confirmation.
 *
 * <p>{@code enteredQuantity}/{@code enteredUnitPrice} are the quote exactly as placed, in
 * {@code uomId}, before conversion — the numbers every amount on the line is priced from (plan 15).
 */
public record SalesOrderLineSpec(
        UUID productId, UUID uomId, BigDecimal orderedQuantity, BigDecimal unitPrice,
        BigDecimal enteredQuantity, BigDecimal enteredUnitPrice) {
}
