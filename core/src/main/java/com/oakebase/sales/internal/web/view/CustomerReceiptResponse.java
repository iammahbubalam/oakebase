package com.oakebase.sales.internal.web.view;

import com.oakebase.sales.api.type.PaidDocumentType;
import com.oakebase.sales.api.type.PaymentMethod;
import com.oakebase.shared.Code;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A receipt and what it settled. {@code allocations} are the matches in force, oldest first; {@code unallocatedAmount} is what
 * is left on the customer's account as a credit (an advance, an overpayment, or a match that was undone).
 * {@code paidDocumentType} / {@code paidDocumentId} are set only when the receipt settled exactly one document - every receipt
 * recorded before receipts could settle several, and still the common case - and are null otherwise.
 */
public record CustomerReceiptResponse(
        UUID id, UUID organizationId, UUID locationId, Code locationCode, @Nullable UUID orgUnitId, UUID customerId,
        Code customerCode,
        String customerName, String receiptNo,
        BigDecimal amount, PaymentMethod paymentMethod, @Nullable String reference, Instant occurredAt,
        @Nullable String memo, Instant createdAt, @Nullable UUID createdBy, @Nullable PaidDocumentType paidDocumentType,
        @Nullable UUID paidDocumentId, List<ReceiptAllocationResponse> allocations, BigDecimal unallocatedAmount) {
}
