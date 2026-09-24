package com.oakebase.sales.internal.web.view;

import java.math.BigDecimal;
import java.util.UUID;

public record SalesInvoiceLineResponse(
        UUID id, UUID deliveryLineId, short lineNo, BigDecimal quantity, BigDecimal unitPrice) {
}
