package com.oakebase.sales.internal.web.request;

import com.oakebase.sales.internal.service.command.CreateSalesOrderCommand;
import com.oakebase.sales.internal.service.command.SalesOrderLineCommand;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record CreateSalesOrderRequest(
        @NotNull UUID organizationId,
        @NotNull UUID locationId,
        @NotNull UUID customerId,
        UUID sourceTemplateId,
        @NotNull Instant occurredAt,
        // The day the goods are wanted (core plan 32), when it is not the day the order is taken. Optional.
        LocalDate scheduledFor,
        @Size(max = 500) String memo,
        @NotEmpty @Size(max = DocumentLimits.MAX_LINES) @Valid List<SalesOrderLineItemRequest> lines) {

    public CreateSalesOrderCommand toCommand() {
        List<SalesOrderLineCommand> lineCommands = lines.stream()
                .map(line -> new SalesOrderLineCommand(line.productId(), line.uomId(),
                        line.quantity(), line.unitPrice()))
                .toList();
        return new CreateSalesOrderCommand(organizationId, locationId, customerId,
                sourceTemplateId, occurredAt, scheduledFor, memo, lineCommands);
    }
}
