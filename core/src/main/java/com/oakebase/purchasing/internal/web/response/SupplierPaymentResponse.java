package com.oakebase.purchasing.internal.web.response;

import com.oakebase.purchasing.api.type.PaidDocumentType;
import com.oakebase.purchasing.api.type.PaymentMethod;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record SupplierPaymentResponse(
        UUID id, UUID organizationId, UUID branchId, UUID supplierId, String paymentNo,
        BigDecimal amount, PaymentMethod paymentMethod, String reference, Instant occurredAt,
        String memo, Instant createdAt, PaidDocumentType paidDocumentType, UUID paidDocumentId) {
}
