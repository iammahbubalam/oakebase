package com.oakebase.accounting.internal.web.request;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

/** A share of the total, falling due this many days after the document's date. */
public record PaymentTermLineRequest(
        @NotNull @Digits(integer = 3, fraction = 4) BigDecimal percent,
        @NotNull Integer days) {
}
