package com.oakebase.catalog.internal.service.command;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

public record UpdateProductCommand(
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
