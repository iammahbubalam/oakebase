package com.oakebase.sales.internal.web.request;

import com.oakebase.sales.api.type.PaidDocumentType;
import com.oakebase.sales.api.type.PaymentMethod;
import com.oakebase.sales.internal.service.command.RecordCustomerReceiptCommand;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Money received from a customer. Which invoices it settles is one of three things: the one document named by
 * {@code paidDocumentType} + {@code paidDocumentId} (the whole amount - the original shape), a list of
 * {@code allocations} (several invoices, and the remainder stays on the customer's account as a credit), or neither (an advance,
 * all of it a credit until applied). The shorthand and the list together are refused.
 */
public record RecordCustomerReceiptRequest(
        @NotNull UUID organizationId,
        @NotNull UUID locationId,
        @NotNull UUID customerId,
        @NotNull @Positive @Digits(integer = 15, fraction = 4) BigDecimal amount,
        @NotNull PaymentMethod paymentMethod,
        @Size(max = 100) String reference,
        @NotNull Instant occurredAt,
        @Size(max = 500) String memo,
        PaidDocumentType paidDocumentType,
        UUID paidDocumentId,
        @Size(max = DocumentLimits.MAX_RECEIPT_ALLOCATIONS) List<@Valid ReceiptAllocationRequest> allocations) {

    public RecordCustomerReceiptCommand toCommand() {
        return RecordCustomerReceiptCommand.fromRequest(organizationId, locationId, customerId, amount, paymentMethod,
                reference, occurredAt, memo, paidDocumentType, paidDocumentId,
                allocations == null ? null : allocations.stream().map(ReceiptAllocationRequest::toCommand).toList());
    }
}
