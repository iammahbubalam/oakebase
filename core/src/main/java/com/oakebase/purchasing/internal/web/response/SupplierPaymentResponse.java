package com.oakebase.purchasing.internal.web.response;

import org.jspecify.annotations.Nullable;
import com.oakebase.purchasing.api.type.PaidDocumentType;
import com.oakebase.purchasing.api.type.PaymentMethod;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record SupplierPaymentResponse(
        UUID id, UUID organizationId, UUID branchId, UUID supplierId, String paymentNo,
        BigDecimal amount, PaymentMethod paymentMethod, @Nullable String reference, Instant occurredAt,
        @Nullable String memo, Instant createdAt, PaidDocumentType paidDocumentType, UUID paidDocumentId) {
}
