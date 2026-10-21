package com.oakebase.sales.internal.web.request;

import com.oakebase.sales.internal.service.command.ApplyReceiptCommand;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

/** More of a receipt's unallocated money applied to invoices. */
public record ApplyReceiptRequest(
        @NotEmpty @Size(max = DocumentLimits.MAX_RECEIPT_ALLOCATIONS) List<@Valid ReceiptAllocationRequest> allocations) {

    public ApplyReceiptCommand toCommand(UUID receiptId) {
        return new ApplyReceiptCommand(receiptId, allocations.stream().map(ReceiptAllocationRequest::toCommand).toList());
    }
}
