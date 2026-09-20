package com.oakebase.purchasing.internal.web.request;

import com.oakebase.purchasing.api.type.PaymentMethod;
import com.oakebase.purchasing.internal.service.command.DirectPurchaseLineCommand;
import com.oakebase.purchasing.internal.service.command.RecordDirectPurchaseCommand;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record RecordDirectPurchaseRequest(
        @NotNull UUID organizationId,
        @NotNull UUID branchId,
        @NotNull UUID warehouseId,
        @NotNull UUID supplierId,
        @NotNull PaymentMethod paymentMethod,
        @NotNull Instant occurredAt,
        @Size(max = 500) String memo,
        @NotEmpty @Valid List<DirectPurchaseLineItemRequest> lines) {

    public RecordDirectPurchaseCommand toCommand() {
        List<DirectPurchaseLineCommand> lineCommands = lines.stream()
                .map(line -> new DirectPurchaseLineCommand(line.productId(), line.uomId(),
                        line.quantity(), line.unitCost(), line.batchNo(), line.manufacturedOn(),
                        line.expiresOn()))
                .toList();
        return new RecordDirectPurchaseCommand(organizationId, branchId, warehouseId, supplierId,
                paymentMethod, occurredAt, memo, lineCommands);
    }
}
