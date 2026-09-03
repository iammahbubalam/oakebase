package com.oakebase.catalog.internal.web.request;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.UUID;

public record SetPriceRequest(
        @NotNull UUID organizationId,
        @NotNull @DecimalMin("0") BigDecimal price) {
}
