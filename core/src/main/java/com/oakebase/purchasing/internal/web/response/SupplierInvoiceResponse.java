package com.oakebase.purchasing.internal.web.response;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record SupplierInvoiceResponse(
        UUID id, UUID organizationId, UUID branchId, UUID supplierId, String invoiceNo,
        String supplierInvoiceNo, LocalDate invoiceDate, LocalDate dueDate, Instant occurredAt,
        String memo, Instant createdAt, List<SupplierInvoiceLineResponse> lines) {
}
