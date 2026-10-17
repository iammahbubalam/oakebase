package com.oakebase.sales.internal.web.view;

import com.oakebase.shared.Code;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.util.UUID;

/** {@code orderedQuantity}/{@code deliveredQuantity}/{@code unitPrice} are in the product's base unit;
 *  {@code enteredQuantity}/{@code enteredUnitPrice} are the quote as placed in {@code uomId}, and
 *  {@code lineTotal} is what the line is worth, priced from that quote (plan 15). The three prices
 *  and {@code lineTotal} are null on a prepared draft's line not priced yet (plan 16). */
public record SalesOrderLineResponse(
        UUID id, short lineNo, UUID productId, Code productCode, String productName, UUID uomId, Code uomCode, UUID baseUomId, Code baseUomCode, BigDecimal orderedQuantity,
        BigDecimal deliveredQuantity, @Nullable BigDecimal unitPrice, BigDecimal enteredQuantity,
        @Nullable BigDecimal enteredUnitPrice, @Nullable BigDecimal lineTotal) {
}
