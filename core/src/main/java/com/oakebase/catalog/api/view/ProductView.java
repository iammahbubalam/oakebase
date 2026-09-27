package com.oakebase.catalog.api.view;

import org.jspecify.annotations.Nullable;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

public record ProductView(
        UUID id,
        UUID organizationId,
        Code code,
        String name,
        @Nullable String description,
        @Nullable UUID categoryId,
        UUID baseUomId,
        @Nullable UUID taxCodeId,
        @Nullable UUID parentProductId,
        @Nullable String brand,
        @Nullable String barcode,
        @Nullable String manufacturer,
        @Nullable BigDecimal netWeight,
        @Nullable String packSize,
        @Nullable String countryOfOrigin,
        @Nullable BigDecimal reorderPoint,
        Map<String, Object> attributes,
        boolean batchTracked,
        @Nullable Integer shelfLifeDays,
        LifecycleStatus status,
        long version) {
}
