package com.oakebase.sales.internal.service.command;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record RecordDeliveryCommand(
        UUID salesOrderId, Instant occurredAt, String memo, List<DeliveryLineCommand> lines) {
}
