package com.oakebase.catalog.api.view;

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
        String description,
        UUID categoryId,
        UUID baseUomId,
        UUID taxCodeId,
        UUID parentProductId,
        String brand,
        String barcode,
        String manufacturer,
        BigDecimal netWeight,
        String packSize,
        String countryOfOrigin,
        BigDecimal reorderPoint,
        Map<String, Object> attributes,
        boolean batchTracked,
        Integer shelfLifeDays,
        LifecycleStatus status,
        long version) {
}
