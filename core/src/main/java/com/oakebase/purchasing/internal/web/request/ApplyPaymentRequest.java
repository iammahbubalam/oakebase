package com.oakebase.purchasing.internal.web.request;

import com.oakebase.purchasing.internal.service.command.ApplyPaymentCommand;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

/** More of a payment's unallocated money applied to bills. */
public record ApplyPaymentRequest(
        @NotEmpty @Size(max = PaymentAllocationLimits.MAX_ALLOCATIONS) List<@Valid PaymentAllocationRequest> allocations) {

    public ApplyPaymentCommand toCommand(UUID paymentId) {
        return new ApplyPaymentCommand(paymentId, allocations.stream().map(PaymentAllocationRequest::toCommand).toList());
    }
}
