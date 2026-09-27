package com.oakebase.sales.internal.web.view;

import com.oakebase.sales.api.type.RecurringOrderTemplateStatus;
import com.oakebase.shared.Code;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record RecurringOrderTemplateResponse(
        UUID id, UUID organizationId, UUID branchId, Code branchCode, UUID warehouseId, Code warehouseCode,
        UUID customerId, Code customerCode, String customerName,
        int everyNWeeks, LocalDate startsOn, @Nullable LocalDate endsOn, RecurringOrderTemplateStatus status,
        @Nullable String memo, List<DeliverySlotResponse> slots, Instant createdAt, Instant updatedAt,
        long version) {
}
