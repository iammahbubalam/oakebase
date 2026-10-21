package com.oakebase.sales.internal.web.request;

import com.oakebase.sales.api.type.PaidDocumentType;
import com.oakebase.sales.internal.service.command.RecordCustomerReceiptCommand;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.util.UUID;

/** An amount of a receipt to apply to one document. */
public record ReceiptAllocationRequest(
        @NotNull PaidDocumentType documentType,
        @NotNull UUID documentId,
        @NotNull @Positive @Digits(integer = 15, fraction = 4) BigDecimal amount) {

    RecordCustomerReceiptCommand.Allocation toCommand() {
        return new RecordCustomerReceiptCommand.Allocation(documentType, documentId, amount);
    }
}
