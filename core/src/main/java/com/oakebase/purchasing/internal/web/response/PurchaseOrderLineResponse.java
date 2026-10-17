package com.oakebase.purchasing.internal.web.response;

import com.oakebase.shared.Code;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.util.UUID;

public record PurchaseOrderLineResponse(
        UUID id, short lineNo, UUID productId, Code productCode, String productName, UUID uomId, Code uomCode, UUID baseUomId, Code baseUomCode, BigDecimal orderedQuantity,
        BigDecimal receivedQuantity, BigDecimal unitCost, @Nullable UUID taxCodeId) {
}
