package com.oakebase.sales.internal.web.view;

import com.oakebase.sales.api.type.InvoiceStatus;
import com.oakebase.customer.api.view.DeliveryPointView;
import com.oakebase.shared.Code;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record DeliveryResponse(
        UUID id, UUID organizationId, UUID locationId, Code locationCode, @Nullable UUID orgUnitId, 
        UUID customerId, Code customerCode, String customerName,
        @Nullable DeliveryPointView deliveryPoint,
        UUID salesOrderId, String deliveryNo, @Nullable UUID reversalOfId, Instant occurredAt, @Nullable String memo,
        Instant createdAt, @Nullable UUID createdBy, InvoiceStatus invoiceStatus, List<DeliveryLineResponse> lines) {
}
