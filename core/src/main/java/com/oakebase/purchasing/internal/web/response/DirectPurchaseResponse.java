package com.oakebase.purchasing.internal.web.response;

import org.jspecify.annotations.Nullable;
import com.oakebase.purchasing.api.type.PaymentStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record DirectPurchaseResponse(
        UUID id, UUID organizationId, UUID branchId, UUID warehouseId, UUID supplierId,
        String referenceNo, Instant occurredAt, @Nullable String memo, Instant createdAt,
        PaymentStatus paymentStatus, BigDecimal amountOutstanding,
        List<DirectPurchaseLineResponse> lines) {
}
