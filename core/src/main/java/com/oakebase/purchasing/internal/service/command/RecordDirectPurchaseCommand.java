package com.oakebase.purchasing.internal.service.command;

import com.oakebase.purchasing.api.type.PaymentMethod;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record RecordDirectPurchaseCommand(
        UUID organizationId, UUID branchId, UUID warehouseId, UUID supplierId,
        PaymentMethod paymentMethod, Instant occurredAt, String memo,
        List<DirectPurchaseLineCommand> lines) {
}
