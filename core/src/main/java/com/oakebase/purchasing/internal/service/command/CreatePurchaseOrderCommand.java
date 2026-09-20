package com.oakebase.purchasing.internal.service.command;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record CreatePurchaseOrderCommand(
        UUID organizationId, UUID branchId, UUID supplierId, Instant occurredAt, String memo,
        List<PurchaseOrderLineCommand> lines) {
}
