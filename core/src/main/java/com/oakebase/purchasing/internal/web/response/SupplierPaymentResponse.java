package com.oakebase.purchasing.internal.web.response;

import com.oakebase.purchasing.api.type.PaidDocumentType;
import com.oakebase.purchasing.api.type.PaymentMethod;
import com.oakebase.shared.Code;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A payment and what it settled. {@code allocations} are the matches in force, oldest first; {@code unallocatedAmount} is what is
 * left on the supplier's account as a debit (an advance, an overpayment, or a match that was undone).
 * {@code paidDocumentType} / {@code paidDocumentId} are set only when the payment settled exactly one document - every payment
 * recorded before payments could settle several, and still the common case - and are null otherwise.
 */
public record SupplierPaymentResponse(
        UUID id, UUID organizationId, UUID supplierId, Code supplierCode,
        String supplierName, String paymentNo,
        BigDecimal amount, PaymentMethod paymentMethod, @Nullable String reference, Instant occurredAt,
        @Nullable String memo, Instant createdAt, @Nullable UUID createdBy, @Nullable PaidDocumentType paidDocumentType,
        @Nullable UUID paidDocumentId, List<PaymentAllocationResponse> allocations, BigDecimal unallocatedAmount) {
}
