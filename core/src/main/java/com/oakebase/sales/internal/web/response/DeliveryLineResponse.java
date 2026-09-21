package com.oakebase.sales.internal.web.response;

import java.math.BigDecimal;
import java.util.UUID;

public record DeliveryLineResponse(
        UUID id, UUID salesOrderLineId, short lineNo, UUID productId, UUID uomId, UUID batchId,
        BigDecimal quantity, BigDecimal unitCost) {
}
