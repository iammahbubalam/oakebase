package com.oakebase.sales.internal.web.view;

import org.jspecify.annotations.Nullable;
import com.oakebase.sales.api.type.PaymentStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record SalesInvoiceResponse(
        UUID id, UUID organizationId, UUID branchId, UUID customerId, String invoiceNo,
        Instant occurredAt, @Nullable String memo, Instant createdAt, PaymentStatus paymentStatus,
        BigDecimal amountOutstanding, List<SalesInvoiceLineResponse> lines) {
}
