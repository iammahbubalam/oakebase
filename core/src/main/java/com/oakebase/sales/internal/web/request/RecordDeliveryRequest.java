package com.oakebase.sales.internal.web.request;

import com.oakebase.sales.internal.service.command.DeliveryLineCommand;
import com.oakebase.sales.internal.service.command.RecordDeliveryCommand;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record RecordDeliveryRequest(
        @NotNull UUID salesOrderId,
        @NotNull Instant occurredAt,
        @Size(max = 500) String memo,
        @NotEmpty @Size(max = DocumentLimits.MAX_LINES) List<@Valid DeliveryLineItemRequest> lines) {

    public RecordDeliveryCommand toCommand() {
        List<DeliveryLineCommand> lineCommands = lines.stream()
                .map(line -> new DeliveryLineCommand(line.salesOrderLineId(), line.quantity()))
                .toList();
        return new RecordDeliveryCommand(salesOrderId, occurredAt, memo, lineCommands);
    }
}
