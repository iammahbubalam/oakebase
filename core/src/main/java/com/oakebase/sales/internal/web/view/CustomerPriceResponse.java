package com.oakebase.sales.internal.web.view;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record CustomerPriceResponse(
        UUID id, UUID organizationId, UUID customerId, UUID productId, UUID uomId,
        BigDecimal unitPrice, Instant effectiveFrom, Instant createdAt) {
}
