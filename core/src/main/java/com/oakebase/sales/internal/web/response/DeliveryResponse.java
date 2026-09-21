package com.oakebase.sales.internal.web.response;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record DeliveryResponse(
        UUID id, UUID organizationId, UUID branchId, UUID warehouseId, UUID customerId,
        UUID salesOrderId, String deliveryNo, UUID reversalOfId, Instant occurredAt, String memo,
        Instant createdAt, List<DeliveryLineResponse> lines) {
}
