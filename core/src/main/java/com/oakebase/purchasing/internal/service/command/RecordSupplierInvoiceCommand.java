package com.oakebase.purchasing.internal.service.command;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * @param dueDate       {@code null} derives it from {@code SupplierView.paymentTermsDays}
 * @param paymentTermId optional: how the invoice falls due, split into instalments (core plan 43, X3e); not together with
 *                      {@code dueDate}
 */
public record RecordSupplierInvoiceCommand(
        UUID organizationId, UUID supplierId, String supplierInvoiceNo,
        LocalDate invoiceDate, LocalDate dueDate, Instant occurredAt, String memo,
        List<SupplierInvoiceLineCommand> lines, UUID paymentTermId) {

    /** An invoice that names no payment term. */
    public RecordSupplierInvoiceCommand(UUID organizationId, UUID supplierId, String supplierInvoiceNo, LocalDate invoiceDate,
                                        LocalDate dueDate, Instant occurredAt, String memo, List<SupplierInvoiceLineCommand> lines) {
        this(organizationId, supplierId, supplierInvoiceNo, invoiceDate, dueDate, occurredAt, memo, lines, null);
    }
}
