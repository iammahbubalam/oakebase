package com.oakebase.purchasing.internal.service.command;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record RecordDirectPurchaseCommand(
        UUID organizationId, UUID branchId, UUID warehouseId, UUID supplierId,
        Instant occurredAt, String memo, List<DirectPurchaseLineCommand> lines) {
}
