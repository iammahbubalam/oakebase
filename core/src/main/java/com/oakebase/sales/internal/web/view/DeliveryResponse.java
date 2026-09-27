package com.oakebase.sales.internal.web.view;

import org.jspecify.annotations.Nullable;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record DeliveryResponse(
        UUID id, UUID organizationId, UUID branchId, UUID warehouseId, UUID customerId,
        UUID salesOrderId, String deliveryNo, @Nullable UUID reversalOfId, Instant occurredAt, @Nullable String memo,
        Instant createdAt, List<DeliveryLineResponse> lines) {
}
