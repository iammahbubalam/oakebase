package com.oakebase.sales.internal.service.command;

import com.oakebase.sales.api.type.PaidDocumentType;
import com.oakebase.sales.api.type.PaymentMethod;
import com.oakebase.sales.internal.error.SalesError;

import com.oakebase.platform.api.error.DomainException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Money received from a customer, and which invoices it settles (core plan 43, X3c): none (an advance), one, or several. The
 * single-document shorthand of the request is turned into a one-element list before it gets here.
 */
public record RecordCustomerReceiptCommand(
        UUID organizationId, UUID locationId, UUID customerId, BigDecimal amount,
        PaymentMethod paymentMethod, String reference, Instant occurredAt, String memo,
        List<Allocation> allocations) {

    /** An amount of the receipt to apply to one document. */
    public record Allocation(PaidDocumentType documentType, UUID documentId, BigDecimal amount) {
    }

    public RecordCustomerReceiptCommand {
        allocations = allocations == null ? List.of() : List.copyOf(allocations);
    }

    /**
     * What the request says, as a command: the single-document shorthand (both fields) becomes one allocation of the whole
     * amount; a list is taken as it is; neither is an advance with nothing allocated.
     *
     * @throws DomainException {@code RECEIPT_ALLOCATION_AMBIGUOUS} if the shorthand and a list are both given, or only half of the
     *                         shorthand is
     */
    public static RecordCustomerReceiptCommand fromRequest(UUID organizationId, UUID locationId, UUID customerId, BigDecimal amount,
                                                           PaymentMethod paymentMethod, String reference, Instant occurredAt,
                                                           String memo, PaidDocumentType paidDocumentType, UUID paidDocumentId,
                                                           List<Allocation> allocations) {
        boolean shorthand = paidDocumentType != null || paidDocumentId != null;
        boolean list = allocations != null && !allocations.isEmpty();
        if ((paidDocumentType == null) != (paidDocumentId == null) || (shorthand && list)) {
            throw new DomainException(SalesError.RECEIPT_ALLOCATION_AMBIGUOUS,
                    "send paidDocumentType and paidDocumentId together, or a list of allocations, or neither - not a mixture");
        }
        return shorthand
                ? payingOne(organizationId, locationId, customerId, amount, paymentMethod, reference, occurredAt, memo,
                paidDocumentType, paidDocumentId)
                : new RecordCustomerReceiptCommand(organizationId, locationId, customerId, amount, paymentMethod, reference,
                occurredAt, memo, allocations);
    }

    /** The whole amount against one document - the original shape of a receipt, and what a quick sale does. */
    public static RecordCustomerReceiptCommand payingOne(UUID organizationId, UUID locationId, UUID customerId, BigDecimal amount,
                                                         PaymentMethod paymentMethod, String reference, Instant occurredAt,
                                                         String memo, PaidDocumentType documentType, UUID documentId) {
        return new RecordCustomerReceiptCommand(organizationId, locationId, customerId, amount, paymentMethod, reference,
                occurredAt, memo, List.of(new Allocation(documentType, documentId, amount)));
    }
}
