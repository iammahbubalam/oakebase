package com.oakebase.sales.internal.web.view;

import com.oakebase.accounting.api.view.InstalmentView;
import com.oakebase.sales.api.type.PaymentStatus;
import com.oakebase.shared.Code;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * @param instalments when the invoice falls due and how much of it on each day, oldest first; empty when nothing says
 *                    (no payment term, and the customer has no net days)
 */
public record SalesInvoiceResponse(
        UUID id, UUID organizationId, UUID locationId, Code locationCode, @Nullable UUID orgUnitId, UUID customerId,
        Code customerCode,
        String customerName, String invoiceNo,
        Instant occurredAt, @Nullable String memo, Instant createdAt, @Nullable UUID createdBy, PaymentStatus paymentStatus,
        BigDecimal amountOutstanding, List<SalesInvoiceLineResponse> lines, List<InstalmentView> instalments) {
}
