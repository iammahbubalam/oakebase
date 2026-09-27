package com.oakebase.purchasing.internal.web.response;

import org.jspecify.annotations.Nullable;
import java.math.BigDecimal;
import java.util.UUID;

public record DirectPurchaseLineResponse(
        UUID id, short lineNo, UUID productId, UUID uomId, @Nullable UUID batchId, BigDecimal quantity,
        BigDecimal unitCost) {
}
