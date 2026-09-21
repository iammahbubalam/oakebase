package com.oakebase.sales.internal.service.command;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record CreateSalesOrderCommand(
        UUID organizationId, UUID branchId, UUID warehouseId, UUID customerId, UUID sourceTemplateId,
        Instant occurredAt, String memo, List<SalesOrderLineCommand> lines) {
}
