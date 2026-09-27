package com.oakebase.purchasing.internal.web.response;

import com.oakebase.purchasing.api.type.PaymentStatus;
import com.oakebase.shared.Code;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record SupplierInvoiceResponse(
        UUID id, UUID organizationId, UUID branchId, Code branchCode, UUID supplierId, Code supplierCode,
        String supplierName, String invoiceNo,
        String supplierInvoiceNo, LocalDate invoiceDate, LocalDate dueDate, Instant occurredAt,
        @Nullable String memo, Instant createdAt, PaymentStatus paymentStatus, BigDecimal amountOutstanding,
        List<SupplierInvoiceLineResponse> lines) {
}
