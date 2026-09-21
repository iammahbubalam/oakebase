package com.oakebase.purchasing.internal.service.command;

import com.oakebase.purchasing.api.type.PaidDocumentType;
import com.oakebase.purchasing.api.type.PaymentMethod;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record RecordSupplierPaymentCommand(
        UUID organizationId, UUID branchId, UUID supplierId, BigDecimal amount,
        PaymentMethod paymentMethod, String reference, Instant occurredAt, String memo,
        PaidDocumentType paidDocumentType, UUID paidDocumentId) {
}
