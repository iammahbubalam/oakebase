package com.oakebase.sales.internal.web.response;

import java.math.BigDecimal;
import java.util.UUID;

public record SalesOrderLineResponse(
        UUID id, short lineNo, UUID productId, UUID uomId, BigDecimal orderedQuantity,
        BigDecimal deliveredQuantity, BigDecimal unitPrice) {
}
