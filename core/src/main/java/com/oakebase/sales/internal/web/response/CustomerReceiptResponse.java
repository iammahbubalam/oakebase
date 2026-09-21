package com.oakebase.sales.internal.web.response;

import com.oakebase.sales.api.type.PaidDocumentType;
import com.oakebase.sales.api.type.PaymentMethod;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record CustomerReceiptResponse(
        UUID id, UUID organizationId, UUID branchId, UUID customerId, String receiptNo,
        BigDecimal amount, PaymentMethod paymentMethod, String reference, Instant occurredAt,
        String memo, Instant createdAt, PaidDocumentType paidDocumentType, UUID paidDocumentId) {
}
