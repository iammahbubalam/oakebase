package com.oakebase.purchasing.internal.web.request;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.util.UUID;

/** @param quantity in {@code uomId}'s unit — converted to the product's base unit by the service. */
public record PurchaseOrderLineItemRequest(
        @NotNull UUID productId,
        @NotNull UUID uomId,
        @NotNull @Positive @Digits(integer = 13, fraction = 6) BigDecimal quantity,
        @NotNull @Positive @Digits(integer = 15, fraction = 4) BigDecimal unitCost,
        UUID taxCodeId) {
}
