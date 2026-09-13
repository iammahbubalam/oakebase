package com.oakebase.catalog.api.view;

import java.math.BigDecimal;
import java.util.UUID;

public record UomConversionView(
        UUID id,
        UUID productId,
        UUID fromUomId,
        UUID toUomId,
        BigDecimal factor) {
}
