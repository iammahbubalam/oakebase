package com.oakebase.purchasing.internal.service.command;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** @param dueDate {@code null} derives it from {@code SupplierView.paymentTermsDays}. */
public record RecordSupplierInvoiceCommand(
        UUID organizationId, UUID branchId, UUID supplierId, String supplierInvoiceNo,
        LocalDate invoiceDate, LocalDate dueDate, Instant occurredAt, String memo,
        List<SupplierInvoiceLineCommand> lines) {
}
