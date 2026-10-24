package com.oakebase.purchasing.internal.service.command;

import java.util.List;
import java.util.UUID;

/** More of an existing payment's money applied to bills (core plan 43, X3d). */
public record ApplyPaymentCommand(UUID paymentId, List<RecordSupplierPaymentCommand.Allocation> allocations) {

    public ApplyPaymentCommand {
        allocations = allocations == null ? List.of() : List.copyOf(allocations);
    }
}
