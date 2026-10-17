package com.oakebase.purchasing.internal.web.response;

import com.oakebase.purchasing.api.type.InvoiceStatus;
import com.oakebase.organization.api.view.LocationRef;
import com.oakebase.shared.Code;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record GoodsReceiptResponse(
        UUID id, UUID organizationId, LocationRef location, @Nullable UUID orgUnitId, 
        UUID supplierId, Code supplierCode, String supplierName,
        UUID purchaseOrderId, String grnNo, @Nullable UUID reversalOfId, Instant occurredAt, @Nullable String memo,
        Instant createdAt, @Nullable UUID createdBy, InvoiceStatus invoiceStatus, List<GoodsReceiptLineResponse> lines) {
}
