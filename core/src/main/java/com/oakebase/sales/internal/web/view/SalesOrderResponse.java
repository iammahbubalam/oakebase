package com.oakebase.sales.internal.web.view;

import com.oakebase.sales.api.type.SalesOrderStatus;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** @param scheduledFor the delivery date of a draft prepared from {@code sourceTemplateId}, else null */
public record SalesOrderResponse(
        UUID id, UUID organizationId, UUID branchId, UUID warehouseId, UUID customerId,
        UUID sourceTemplateId, LocalDate scheduledFor, String orderNo, SalesOrderStatus status, Instant occurredAt,
        String memo, long version, List<SalesOrderLineResponse> lines) {
}
