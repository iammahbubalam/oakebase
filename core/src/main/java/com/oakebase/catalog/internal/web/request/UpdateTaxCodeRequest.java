package com.oakebase.catalog.internal.web.request;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.UUID;

/** Code is absent: immutable once set, per {@code LifecycleEntity}. */
public record UpdateTaxCodeRequest(
        @NotNull UUID organizationId,
        @NotBlank @Size(max = 100) String name,
        @NotNull @DecimalMin("0") @DecimalMax("100") BigDecimal rate,
        Boolean priceInclusive,
        UUID inputAccountId,
        UUID outputAccountId) {

    public boolean priceInclusiveOrDefault() {
        return Boolean.TRUE.equals(priceInclusive);
    }
}
