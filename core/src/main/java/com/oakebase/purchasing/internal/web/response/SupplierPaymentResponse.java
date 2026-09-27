package com.oakebase.purchasing.internal.web.response;

import com.oakebase.purchasing.api.type.PaidDocumentType;
import com.oakebase.purchasing.api.type.PaymentMethod;
import com.oakebase.shared.Code;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record SupplierPaymentResponse(
        UUID id, UUID organizationId, UUID branchId, Code branchCode, UUID supplierId, Code supplierCode,
        String supplierName, String paymentNo,
        BigDecimal amount, PaymentMethod paymentMethod, @Nullable String reference, Instant occurredAt,
        @Nullable String memo, Instant createdAt, PaidDocumentType paidDocumentType, UUID paidDocumentId) {
}
