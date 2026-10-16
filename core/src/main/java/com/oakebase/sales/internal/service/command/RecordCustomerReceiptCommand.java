package com.oakebase.sales.internal.service.command;

import com.oakebase.sales.api.type.PaidDocumentType;
import com.oakebase.sales.api.type.PaymentMethod;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record RecordCustomerReceiptCommand(
        UUID organizationId, UUID locationId, UUID customerId, BigDecimal amount,
        PaymentMethod paymentMethod, String reference, Instant occurredAt, String memo,
        PaidDocumentType paidDocumentType, UUID paidDocumentId) {
}
