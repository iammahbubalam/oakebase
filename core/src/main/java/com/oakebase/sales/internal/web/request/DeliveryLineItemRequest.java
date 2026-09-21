package com.oakebase.sales.internal.web.request;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.util.UUID;

/** @param quantity in the product's base unit — see {@code DeliveryLineCommand}'s own javadoc. */
public record DeliveryLineItemRequest(
        @NotNull UUID salesOrderLineId,
        @NotNull @Positive @Digits(integer = 13, fraction = 6) BigDecimal quantity) {
}
