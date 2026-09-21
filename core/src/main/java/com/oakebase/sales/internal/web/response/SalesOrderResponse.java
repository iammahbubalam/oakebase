package com.oakebase.sales.internal.web.response;

import com.oakebase.sales.api.type.SalesOrderStatus;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record SalesOrderResponse(
        UUID id, UUID organizationId, UUID branchId, UUID warehouseId, UUID customerId,
        UUID sourceTemplateId, String orderNo, SalesOrderStatus status, Instant occurredAt,
        String memo, long version, List<SalesOrderLineResponse> lines) {
}
