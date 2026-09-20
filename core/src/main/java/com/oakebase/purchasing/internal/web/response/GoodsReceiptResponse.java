package com.oakebase.purchasing.internal.web.response;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record GoodsReceiptResponse(
        UUID id, UUID organizationId, UUID branchId, UUID warehouseId, UUID supplierId,
        UUID purchaseOrderId, String grnNo, UUID reversalOfId, Instant occurredAt, String memo,
        Instant createdAt, List<GoodsReceiptLineResponse> lines) {
}
