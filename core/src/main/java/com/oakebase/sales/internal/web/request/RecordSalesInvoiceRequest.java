package com.oakebase.sales.internal.web.request;

import com.oakebase.sales.internal.service.command.RecordSalesInvoiceCommand;
import com.oakebase.sales.internal.service.command.SalesInvoiceLineCommand;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record RecordSalesInvoiceRequest(
        @NotNull UUID organizationId,
        @NotNull UUID locationId,
        @NotNull UUID customerId,
        @NotNull Instant occurredAt,
        @Size(max = 500) String memo,
        @NotEmpty @Size(max = DocumentLimits.MAX_LINES) List<@Valid SalesInvoiceLineItemRequest> lines,
        /* How the invoice falls due: an active payment term of this organization. Omit to use the customer's own net days, or no due date. */
        UUID paymentTermId) {

    public RecordSalesInvoiceCommand toCommand() {
        List<SalesInvoiceLineCommand> lineCommands = lines.stream()
                .map(line -> new SalesInvoiceLineCommand(line.deliveryLineId(), line.quantity(),
                        line.unitPrice()))
                .toList();
        return new RecordSalesInvoiceCommand(organizationId, locationId, customerId, occurredAt, memo,
                lineCommands, paymentTermId);
    }
}
