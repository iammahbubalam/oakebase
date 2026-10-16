package com.oakebase.inventory.internal.web.request;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;

/** What the receiver counted on one dispatched line; below what was sent, the difference is a shortage. */
public record ReceiveLineItemRequest(
        @NotNull @Positive Integer lineNo,
        @NotNull @PositiveOrZero @Digits(integer = 13, fraction = 6) BigDecimal quantity) {
}
