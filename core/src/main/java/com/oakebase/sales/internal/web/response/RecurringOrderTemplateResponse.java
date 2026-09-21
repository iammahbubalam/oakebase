package com.oakebase.sales.internal.web.response;

import com.oakebase.sales.api.type.Frequency;
import com.oakebase.sales.api.type.RecurringOrderTemplateStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record RecurringOrderTemplateResponse(
        UUID id, UUID organizationId, UUID branchId, UUID warehouseId, UUID customerId,
        UUID productId, UUID uomId, BigDecimal quantity, BigDecimal unitPrice, Frequency frequency,
        Short dayOfWeek, RecurringOrderTemplateStatus status, String memo, Instant createdAt,
        Instant updatedAt, long version) {
}
