package com.oakebase.purchasing.internal.web.response;

import java.math.BigDecimal;
import java.util.UUID;

public record SupplierInvoiceLineResponse(
        UUID id, UUID goodsReceiptLineId, short lineNo, BigDecimal quantity, BigDecimal unitCost,
        UUID taxCodeId, BigDecimal taxRate, boolean priceInclusive, BigDecimal taxAmount) {
}
