package com.oakebase.sales.internal.service.command;

import java.util.List;
import java.util.UUID;

/** More of an existing receipt's money applied to invoices (core plan 43, X3c). */
public record ApplyReceiptCommand(UUID receiptId, List<RecordCustomerReceiptCommand.Allocation> allocations) {

    public ApplyReceiptCommand {
        allocations = allocations == null ? List.of() : List.copyOf(allocations);
    }
}
