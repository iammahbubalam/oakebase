package com.oakebase.sales.internal.service.command;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record RecordSalesInvoiceCommand(
        UUID organizationId, UUID locationId, UUID customerId, Instant occurredAt, String memo,
        List<SalesInvoiceLineCommand> lines) {
}
