package com.oakebase.sales.internal.web.request;

import com.oakebase.sales.api.type.PaidDocumentType;
import com.oakebase.sales.api.type.PaymentMethod;
import com.oakebase.sales.internal.service.command.RecordCustomerReceiptCommand;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record RecordCustomerReceiptRequest(
        @NotNull UUID organizationId,
        @NotNull UUID locationId,
        @NotNull UUID customerId,
        @NotNull @Positive @Digits(integer = 15, fraction = 4) BigDecimal amount,
        @NotNull PaymentMethod paymentMethod,
        @Size(max = 100) String reference,
        @NotNull Instant occurredAt,
        @Size(max = 500) String memo,
        @NotNull PaidDocumentType paidDocumentType,
        @NotNull UUID paidDocumentId) {

    public RecordCustomerReceiptCommand toCommand() {
        return new RecordCustomerReceiptCommand(organizationId, locationId, customerId, amount,
                paymentMethod, reference, occurredAt, memo, paidDocumentType, paidDocumentId);
    }
}
