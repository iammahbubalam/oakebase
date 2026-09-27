package com.oakebase.sales.internal.web.view;

import org.jspecify.annotations.Nullable;
import java.math.BigDecimal;
import java.util.UUID;

public record DeliveryLineResponse(
        UUID id, UUID salesOrderLineId, short lineNo, UUID productId, UUID uomId, @Nullable UUID batchId,
        BigDecimal quantity, BigDecimal unitCost) {
}
