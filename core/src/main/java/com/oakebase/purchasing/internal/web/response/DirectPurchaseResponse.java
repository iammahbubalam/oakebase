package com.oakebase.purchasing.internal.web.response;

import com.oakebase.purchasing.api.type.PaymentStatus;
import com.oakebase.shared.Code;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record DirectPurchaseResponse(
        UUID id, UUID organizationId, UUID branchId, Code branchCode, UUID warehouseId, Code warehouseCode,
        UUID supplierId, Code supplierCode, String supplierName,
        String referenceNo, Instant occurredAt, @Nullable String memo, Instant createdAt,
        PaymentStatus paymentStatus, BigDecimal amountOutstanding,
        List<DirectPurchaseLineResponse> lines) {
}
