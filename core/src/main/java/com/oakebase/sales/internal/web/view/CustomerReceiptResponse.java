package com.oakebase.sales.internal.web.view;

import org.jspecify.annotations.Nullable;
import com.oakebase.sales.api.type.PaidDocumentType;
import com.oakebase.sales.api.type.PaymentMethod;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record CustomerReceiptResponse(
        UUID id, UUID organizationId, UUID branchId, UUID customerId, String receiptNo,
        BigDecimal amount, PaymentMethod paymentMethod, @Nullable String reference, Instant occurredAt,
        @Nullable String memo, Instant createdAt, PaidDocumentType paidDocumentType, UUID paidDocumentId) {
}
