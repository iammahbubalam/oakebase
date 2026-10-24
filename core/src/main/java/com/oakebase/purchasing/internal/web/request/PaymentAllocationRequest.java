package com.oakebase.purchasing.internal.web.request;

import com.oakebase.purchasing.api.type.PaidDocumentType;
import com.oakebase.purchasing.internal.service.command.RecordSupplierPaymentCommand;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.util.UUID;

/** An amount of a payment to apply to one bill. */
public record PaymentAllocationRequest(
        @NotNull PaidDocumentType documentType,
        @NotNull UUID documentId,
        @NotNull @Positive @Digits(integer = 15, fraction = 4) BigDecimal amount) {

    RecordSupplierPaymentCommand.Allocation toCommand() {
        return new RecordSupplierPaymentCommand.Allocation(documentType, documentId, amount);
    }
}
