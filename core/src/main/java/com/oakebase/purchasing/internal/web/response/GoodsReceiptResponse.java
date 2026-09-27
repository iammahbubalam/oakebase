package com.oakebase.purchasing.internal.web.response;

import org.jspecify.annotations.Nullable;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record GoodsReceiptResponse(
        UUID id, UUID organizationId, UUID branchId, UUID warehouseId, UUID supplierId,
        UUID purchaseOrderId, String grnNo, @Nullable UUID reversalOfId, Instant occurredAt, @Nullable String memo,
        Instant createdAt, List<GoodsReceiptLineResponse> lines) {
}
