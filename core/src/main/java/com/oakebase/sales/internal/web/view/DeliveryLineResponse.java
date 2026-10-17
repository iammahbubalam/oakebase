package com.oakebase.sales.internal.web.view;

import com.oakebase.shared.Code;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.util.UUID;

public record DeliveryLineResponse(
        UUID id, UUID salesOrderLineId, short lineNo, UUID productId, Code productCode, String productName,
        UUID uomId, Code uomCode, UUID baseUomId, Code baseUomCode, @Nullable UUID batchId,
        BigDecimal quantity, BigDecimal billedQuantity, BigDecimal unitCost) {
}
