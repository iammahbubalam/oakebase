package com.oakebase.purchasing.internal.web.response;

import com.oakebase.shared.Code;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.util.UUID;

public record GoodsReceiptLineResponse(
        UUID id, UUID purchaseOrderLineId, short lineNo, UUID productId, Code productCode, String productName, UUID uomId, Code uomCode, UUID baseUomId, Code baseUomCode,
        /* null for an untracked product — the nil-uuid sentinel never crosses this boundary. */
        @Nullable UUID batchId, BigDecimal quantity, BigDecimal billedQuantity, BigDecimal unitCost) {
}
