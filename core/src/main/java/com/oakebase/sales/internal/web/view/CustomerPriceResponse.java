package com.oakebase.sales.internal.web.view;

import com.oakebase.shared.Code;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record CustomerPriceResponse(
        UUID id, UUID organizationId, UUID customerId, UUID productId, Code productCode, String productName, UUID uomId, Code uomCode,
        BigDecimal unitPrice, Instant effectiveFrom, Instant createdAt) {
}
