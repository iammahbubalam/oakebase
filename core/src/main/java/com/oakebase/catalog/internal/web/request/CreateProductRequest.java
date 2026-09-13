package com.oakebase.catalog.internal.web.request;

import com.oakebase.shared.Code;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

public record CreateProductRequest(
        @NotNull UUID organizationId,
        @NotNull Code code,
        @NotBlank @Size(max = 200) String name,
        @Size(max = 2000) String description,
        UUID categoryId,
        @NotNull UUID baseUomId,
        UUID taxCodeId,
        UUID parentProductId,
        @Size(max = 100) String brand,
        @Size(max = 64) String barcode,
        @Size(max = 200) String manufacturer,
        @Positive BigDecimal netWeight,
        @Size(max = 50) String packSize,
        @Pattern(regexp = "^[A-Z]{2}$") String countryOfOrigin,
        @PositiveOrZero BigDecimal reorderPoint,
        Map<String, Object> attributes,
        Boolean batchTracked,
        Integer shelfLifeDays) {

    public boolean batchTrackedOrDefault() {
        return Boolean.TRUE.equals(batchTracked);
    }
}
