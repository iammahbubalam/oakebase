package com.oakebase.sales.internal.web.request;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * {@code unitPrice} optional — omitted, it is filled from the customer's own price or the
 * catalog's (plan 16); sent, it is used as-is.
 *
 * @param quantity in {@code uomId}'s unit — converted to the product's base unit by the service.
 */
public record SalesOrderLineItemRequest(
        @NotNull UUID productId,
        @NotNull UUID uomId,
        @NotNull @Positive @Digits(integer = 13, fraction = 6) BigDecimal quantity,
        @PositiveOrZero @Digits(integer = 15, fraction = 4) BigDecimal unitPrice) {
}
