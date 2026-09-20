package com.oakebase.purchasing.internal.web.response;

import com.oakebase.purchasing.api.type.PurchaseOrderStatus;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record PurchaseOrderResponse(
        UUID id, UUID organizationId, UUID branchId, UUID supplierId, String poNo,
        PurchaseOrderStatus status, Instant occurredAt, String memo, long version,
        List<PurchaseOrderLineResponse> lines) {
}
