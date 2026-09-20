package com.oakebase.purchasing.internal.web.request;

import com.oakebase.purchasing.internal.service.command.GoodsReceiptLineCommand;
import com.oakebase.purchasing.internal.service.command.ReceiveGoodsCommand;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ReceiveGoodsRequest(
        @NotNull UUID purchaseOrderId,
        @NotNull UUID warehouseId,
        @NotNull Instant occurredAt,
        @Size(max = 500) String memo,
        @NotEmpty @Valid List<GoodsReceiptLineItemRequest> lines) {

    public ReceiveGoodsCommand toCommand() {
        List<GoodsReceiptLineCommand> lineCommands = lines.stream()
                .map(line -> new GoodsReceiptLineCommand(line.purchaseOrderLineId(), line.uomId(),
                        line.quantity(), line.unitCost(), line.batchNo(), line.manufacturedOn(),
                        line.expiresOn()))
                .toList();
        return new ReceiveGoodsCommand(purchaseOrderId, warehouseId, occurredAt, memo, lineCommands);
    }
}
