package com.oakebase.purchasing.internal.web.response;

import com.oakebase.accounting.api.view.InstalmentView;
import com.oakebase.purchasing.api.type.PaymentStatus;
import com.oakebase.shared.Code;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * @param dueDate     the day the invoice is wholly due - the last instalment's, when it is paid by a term
 * @param instalments when it falls due and how much on each day, oldest first
 */
public record SupplierInvoiceResponse(
        UUID id, UUID organizationId, UUID supplierId, Code supplierCode,
        String supplierName, String invoiceNo,
        String supplierInvoiceNo, LocalDate invoiceDate, LocalDate dueDate, Instant occurredAt,
        @Nullable String memo, Instant createdAt, @Nullable UUID createdBy, PaymentStatus paymentStatus, BigDecimal amountOutstanding,
        List<SupplierInvoiceLineResponse> lines, List<InstalmentView> instalments) {
}
