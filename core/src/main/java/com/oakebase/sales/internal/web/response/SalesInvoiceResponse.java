package com.oakebase.sales.internal.web.response;

import com.oakebase.sales.api.type.PaymentStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record SalesInvoiceResponse(
        UUID id, UUID organizationId, UUID branchId, UUID customerId, String invoiceNo,
        Instant occurredAt, String memo, Instant createdAt, PaymentStatus paymentStatus,
        BigDecimal amountOutstanding, List<SalesInvoiceLineResponse> lines) {
}
