package com.oakebase.purchasing.internal.web.response;

import com.oakebase.purchasing.api.type.PaymentStatus;
import com.oakebase.organization.api.view.LocationRef;
import com.oakebase.shared.Code;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record DirectPurchaseResponse(
        UUID id, UUID organizationId, LocationRef location, @Nullable UUID orgUnitId, 
        UUID supplierId, Code supplierCode, String supplierName,
        String referenceNo, Instant occurredAt, @Nullable String memo, Instant createdAt, @Nullable UUID createdBy,
        PaymentStatus paymentStatus, BigDecimal amountOutstanding,
        List<DirectPurchaseLineResponse> lines) {
}
