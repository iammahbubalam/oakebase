package com.oakebase.catalog.api.view;

import java.math.BigDecimal;
import java.util.UUID;

public record PriceView(
        UUID id,
        UUID organizationId,
        UUID productId,
        BigDecimal price,
        long version) {
}
