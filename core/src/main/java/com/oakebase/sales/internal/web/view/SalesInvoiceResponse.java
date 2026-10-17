package com.oakebase.sales.internal.web.view;

import com.oakebase.sales.api.type.PaymentStatus;
import com.oakebase.shared.Code;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record SalesInvoiceResponse(
        UUID id, UUID organizationId, UUID locationId, Code locationCode, @Nullable UUID orgUnitId, UUID customerId,
        Code customerCode,
        String customerName, String invoiceNo,
        Instant occurredAt, @Nullable String memo, Instant createdAt, @Nullable UUID createdBy, PaymentStatus paymentStatus,
        BigDecimal amountOutstanding, List<SalesInvoiceLineResponse> lines) {
}
