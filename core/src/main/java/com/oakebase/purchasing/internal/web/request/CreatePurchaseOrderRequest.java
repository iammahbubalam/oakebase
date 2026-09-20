package com.oakebase.purchasing.internal.web.request;

import com.oakebase.purchasing.internal.service.command.CreatePurchaseOrderCommand;
import com.oakebase.purchasing.internal.service.command.PurchaseOrderLineCommand;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record CreatePurchaseOrderRequest(
        @NotNull UUID organizationId,
        @NotNull UUID branchId,
        @NotNull UUID supplierId,
        @NotNull Instant occurredAt,
        @Size(max = 500) String memo,
        @NotEmpty @Valid List<PurchaseOrderLineItemRequest> lines) {

    public CreatePurchaseOrderCommand toCommand() {
        List<PurchaseOrderLineCommand> lineCommands = lines.stream()
                .map(line -> new PurchaseOrderLineCommand(line.productId(), line.uomId(),
                        line.quantity(), line.unitCost(), line.taxCodeId()))
                .toList();
        return new CreatePurchaseOrderCommand(organizationId, branchId, supplierId, occurredAt, memo,
                lineCommands);
    }
}
