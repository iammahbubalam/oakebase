package com.oakebase.purchasing.internal.web.response;

import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.util.UUID;

public record PurchaseOrderLineResponse(
        UUID id, short lineNo, UUID productId, UUID uomId, BigDecimal orderedQuantity,
        BigDecimal receivedQuantity, BigDecimal unitCost, @Nullable UUID taxCodeId) {
}
