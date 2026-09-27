package com.oakebase.purchasing.internal.web.response;

import com.oakebase.shared.Code;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.util.UUID;

public record SupplierInvoiceLineResponse(
        UUID id, UUID goodsReceiptLineId, UUID productId, Code productCode, String productName, short lineNo, BigDecimal quantity, BigDecimal unitCost,
        @Nullable UUID taxCodeId, BigDecimal taxRate, boolean priceInclusive, BigDecimal taxAmount) {
}
