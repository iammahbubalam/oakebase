package com.oakebase.sales.internal.web.request;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;
import java.util.UUID;

/** @param unitPrice per base unit; optional — omitted, the line is priced from its order's quote (plan 15) */
public record SalesInvoiceLineItemRequest(
        @NotNull UUID deliveryLineId,
        @NotNull @Positive @Digits(integer = 13, fraction = 6) BigDecimal quantity,
        @PositiveOrZero @Digits(integer = 15, fraction = 4) BigDecimal unitPrice) {
}
