package com.oakebase.sales.internal.service.command;

import com.oakebase.sales.api.type.Frequency;

import java.math.BigDecimal;
import java.util.UUID;

public record CreateRecurringOrderTemplateCommand(
        UUID organizationId, UUID branchId, UUID warehouseId, UUID customerId, UUID productId,
        UUID uomId, BigDecimal quantity, BigDecimal unitPrice, Frequency frequency, Short dayOfWeek,
        String memo) {
}
