package com.oakebase.catalog.internal.service.command;

import com.oakebase.shared.Code;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

public record CreateProductCommand(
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
        Integer shelfLifeDays) {
}
