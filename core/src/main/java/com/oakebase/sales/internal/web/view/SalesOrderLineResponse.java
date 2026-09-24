package com.oakebase.sales.internal.web.view;

import java.math.BigDecimal;
import java.util.UUID;

/** {@code orderedQuantity}/{@code deliveredQuantity}/{@code unitPrice} are in the product's base unit;
 *  {@code enteredQuantity}/{@code enteredUnitPrice} are the quote as placed in {@code uomId}, and
 *  {@code lineTotal} is what the line is worth, priced from that quote (plan 15). */
public record SalesOrderLineResponse(
        UUID id, short lineNo, UUID productId, UUID uomId, BigDecimal orderedQuantity,
        BigDecimal deliveredQuantity, BigDecimal unitPrice, BigDecimal enteredQuantity,
        BigDecimal enteredUnitPrice, BigDecimal lineTotal) {
}
