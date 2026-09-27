package com.oakebase.purchasing.internal.web.response;

import com.oakebase.purchasing.api.type.PurchaseOrderStatus;
import com.oakebase.shared.Code;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record PurchaseOrderResponse(
        UUID id, UUID organizationId, UUID branchId, Code branchCode, UUID supplierId, Code supplierCode,
        String supplierName, String poNo,
        PurchaseOrderStatus status, Instant occurredAt, @Nullable String memo, long version,
        List<PurchaseOrderLineResponse> lines) {
}
