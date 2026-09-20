package com.oakebase.purchasing.internal.web.response;

import com.oakebase.purchasing.api.type.PaymentMethod;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record DirectPurchaseResponse(
        UUID id, UUID organizationId, UUID branchId, UUID warehouseId, UUID supplierId,
        String referenceNo, PaymentMethod paymentMethod, Instant occurredAt, String memo,
        Instant createdAt, List<DirectPurchaseLineResponse> lines) {
}
