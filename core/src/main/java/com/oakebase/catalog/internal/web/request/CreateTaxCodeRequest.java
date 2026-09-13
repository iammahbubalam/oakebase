package com.oakebase.catalog.internal.web.request;

import com.oakebase.shared.Code;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * @param organizationId not stored — checked against {@code TAX_CODE_MANAGE} at the caller's own
 *                        organization. See {@code CreateTaxCodeCommand}.
 */
public record CreateTaxCodeRequest(
        @NotNull UUID organizationId,
        @NotNull Code code,
        @NotBlank @Size(max = 100) String name,
        @NotNull @DecimalMin("0") @DecimalMax("100") BigDecimal rate,
        Boolean priceInclusive,
        UUID inputAccountId,
        UUID outputAccountId) {

    public boolean priceInclusiveOrDefault() {
        return Boolean.TRUE.equals(priceInclusive);
    }
}
