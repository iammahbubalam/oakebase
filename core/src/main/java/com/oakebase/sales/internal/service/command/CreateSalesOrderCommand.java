package com.oakebase.sales.internal.service.command;

import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record CreateSalesOrderCommand(
        UUID organizationId, UUID locationId, UUID customerId, UUID sourceTemplateId,
        Instant occurredAt, @Nullable LocalDate scheduledFor, String memo, List<SalesOrderLineCommand> lines) {
}
