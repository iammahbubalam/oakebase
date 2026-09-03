package com.oakebase.catalog.internal.web.request;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.UUID;

public record CreateUomConversionRequest(
        @NotNull UUID fromUomId,
        @NotNull UUID toUomId,
        @NotNull @DecimalMin(value = "0", inclusive = false) BigDecimal factor) {
}
