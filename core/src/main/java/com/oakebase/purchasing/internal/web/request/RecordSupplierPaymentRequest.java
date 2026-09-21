package com.oakebase.purchasing.internal.web.request;

import com.oakebase.purchasing.api.type.PaidDocumentType;
import com.oakebase.purchasing.api.type.PaymentMethod;
import com.oakebase.purchasing.internal.service.command.RecordSupplierPaymentCommand;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record RecordSupplierPaymentRequest(
        @NotNull UUID organizationId,
        @NotNull UUID branchId,
        @NotNull UUID supplierId,
        @NotNull @Positive @Digits(integer = 15, fraction = 4) BigDecimal amount,
        @NotNull PaymentMethod paymentMethod,
        @Size(max = 100) String reference,
        @NotNull Instant occurredAt,
        @Size(max = 500) String memo,
        @NotNull PaidDocumentType paidDocumentType,
        @NotNull UUID paidDocumentId) {

    public RecordSupplierPaymentCommand toCommand() {
        return new RecordSupplierPaymentCommand(organizationId, branchId, supplierId, amount,
                paymentMethod, reference, occurredAt, memo, paidDocumentType, paidDocumentId);
    }
}
