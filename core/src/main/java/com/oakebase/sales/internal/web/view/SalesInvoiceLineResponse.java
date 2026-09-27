package com.oakebase.sales.internal.web.view;

import com.oakebase.shared.Code;

import java.math.BigDecimal;
import java.util.UUID;

public record SalesInvoiceLineResponse(
        UUID id, UUID deliveryLineId, UUID productId, Code productCode, String productName, short lineNo,
        BigDecimal quantity, BigDecimal unitPrice) {
}
