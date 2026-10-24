package com.oakebase.purchasing.internal.service.command;

import com.oakebase.platform.api.error.DomainException;
import com.oakebase.purchasing.api.type.PaidDocumentType;
import com.oakebase.purchasing.api.type.PaymentMethod;
import com.oakebase.purchasing.internal.error.PurchasingError;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Money paid to a supplier, and which bills it settles (core plan 43, X3d): none (an advance), one, or several. The
 * single-document shorthand of the request is turned into a one-element list before it gets here.
 */
public record RecordSupplierPaymentCommand(
        UUID organizationId, UUID supplierId, BigDecimal amount,
        PaymentMethod paymentMethod, String reference, Instant occurredAt, String memo,
        List<Allocation> allocations) {

    /** An amount of the payment to apply to one bill. */
    public record Allocation(PaidDocumentType documentType, UUID documentId, BigDecimal amount) {
    }

    public RecordSupplierPaymentCommand {
        allocations = allocations == null ? List.of() : List.copyOf(allocations);
    }

    /**
     * What the request says, as a command: the single-document shorthand (both fields) becomes one allocation of the whole
     * amount; a list is taken as it is; neither is an advance with nothing allocated.
     *
     * @throws DomainException {@code PAYMENT_ALLOCATION_AMBIGUOUS} if the shorthand and a list are both given, or only half of
     *                         the shorthand is
     */
    public static RecordSupplierPaymentCommand fromRequest(UUID organizationId, UUID supplierId, BigDecimal amount,
                                                           PaymentMethod paymentMethod, String reference, Instant occurredAt,
                                                           String memo, PaidDocumentType paidDocumentType, UUID paidDocumentId,
                                                           List<Allocation> allocations) {
        boolean shorthand = paidDocumentType != null || paidDocumentId != null;
        boolean list = allocations != null && !allocations.isEmpty();
        if ((paidDocumentType == null) != (paidDocumentId == null) || (shorthand && list)) {
            throw new DomainException(PurchasingError.PAYMENT_ALLOCATION_AMBIGUOUS,
                    "send paidDocumentType and paidDocumentId together, or a list of allocations, or neither - not a mixture");
        }
        return shorthand
                ? new RecordSupplierPaymentCommand(organizationId, supplierId, amount, paymentMethod, reference, occurredAt, memo,
                List.of(new Allocation(paidDocumentType, paidDocumentId, amount)))
                : new RecordSupplierPaymentCommand(organizationId, supplierId, amount, paymentMethod, reference, occurredAt, memo,
                allocations);
    }
}
