package com.oakebase.sales.internal.service.command;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record CreateRecurringOrderTemplateCommand(
        UUID organizationId, UUID branchId, UUID warehouseId, UUID customerId, int everyNWeeks,
        LocalDate startsOn, LocalDate endsOn, String memo, List<DeliverySlotCommand> slots) {
}
