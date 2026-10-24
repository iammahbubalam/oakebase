package com.oakebase.purchasing.internal.web.request;

import com.oakebase.purchasing.api.type.PaidDocumentType;
import com.oakebase.purchasing.api.type.PaymentMethod;
import com.oakebase.purchasing.internal.service.command.RecordSupplierPaymentCommand;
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
 * Money paid to a supplier. Which bills it settles is one of three things: the one document named by
 * {@code paidDocumentType} + {@code paidDocumentId} (the whole amount - the original shape), a list of {@code allocations}
 * (several bills, and the remainder stays on the supplier's account as a debit), or neither (an advance, all of it a debit
 * until applied). The shorthand and the list together are refused.
 */
public record RecordSupplierPaymentRequest(
        @NotNull UUID organizationId,
        @NotNull UUID supplierId,
        @NotNull @Positive @Digits(integer = 15, fraction = 4) BigDecimal amount,
        @NotNull PaymentMethod paymentMethod,
        @Size(max = 100) String reference,
        @NotNull Instant occurredAt,
        @Size(max = 500) String memo,
        PaidDocumentType paidDocumentType,
        UUID paidDocumentId,
        @Size(max = PaymentAllocationLimits.MAX_ALLOCATIONS) List<@Valid PaymentAllocationRequest> allocations) {

    public RecordSupplierPaymentCommand toCommand() {
        return RecordSupplierPaymentCommand.fromRequest(organizationId, supplierId, amount, paymentMethod, reference, occurredAt,
                memo, paidDocumentType, paidDocumentId,
                allocations == null ? null : allocations.stream().map(PaymentAllocationRequest::toCommand).toList());
    }
}
