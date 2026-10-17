package com.oakebase.sales.internal.web.view;

import com.oakebase.sales.api.type.SalesOrderStatus;
import com.oakebase.customer.api.view.DeliveryPointView;
import com.oakebase.shared.Code;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** @param scheduledFor the delivery date of a draft prepared from {@code sourceTemplateId}, else null */
public record SalesOrderResponse(
        UUID id, UUID organizationId, UUID locationId, Code locationCode, @Nullable UUID orgUnitId, 
        UUID customerId, Code customerCode, String customerName,
        @Nullable DeliveryPointView deliveryPoint,
        @Nullable UUID sourceTemplateId, @Nullable LocalDate scheduledFor, String orderNo, SalesOrderStatus status, Instant occurredAt,
        @Nullable String memo, long version, @Nullable UUID createdBy,
        List<SalesOrderLineResponse> lines) {
}
