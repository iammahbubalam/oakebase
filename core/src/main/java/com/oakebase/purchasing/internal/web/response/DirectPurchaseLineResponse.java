package com.oakebase.purchasing.internal.web.response;

import java.math.BigDecimal;
import java.util.UUID;

public record DirectPurchaseLineResponse(
        UUID id, short lineNo, UUID productId, UUID uomId, UUID batchId, BigDecimal quantity,
        BigDecimal unitCost) {
}
