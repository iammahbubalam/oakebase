package com.oakebase.accounting.api.command;

import com.oakebase.accounting.api.view.AllocationView;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Settles one payment against one invoice/purchase, by amount — plan 13's "every purchase is a
 * payable invoice, every payment settles exactly one of them" model. {@code purchasing}'s
 * {@code SupplierPaymentService} calls this right after {@link PostingService#post} returns the
 * payment's own journal entry — never from inside {@code PostingService.post} itself, which stays
 * generic and knows nothing about AR/AP settlement.
 *
 * <p>Not authorization-checked: a module-to-module contract, the caller has already authorized its
 * own document (spec §12.2).
 */
public interface PaymentAllocationService {

    /**
     * Locks {@code invoiceJournalEntryId}, computes what it still owes (the original AR-debit or
     * AP-credit amount — whichever matches the one of {@code customerId}/{@code supplierId} given —
     * on the line tagged with that partner, not every partner-tagged line the entry happens to
     * carry, since nothing stops a document from naming more than one partner's line on the same
     * entry — minus everything already allocated against it), and settles {@code amount} of it.
     *
     * <p>Exactly one of {@code customerId}/{@code supplierId} must be non-null — a customer receipt
     * settling a sales invoice passes {@code customerId}; a supplier payment settling a purchase
     * passes {@code supplierId}. The table this writes to
     * ({@code accounting.payment_allocation}) has never known what either concept is; only this
     * method's own filter does.
     *
     * @throws IllegalArgumentException if not exactly one of {@code customerId}/{@code supplierId}
     *         is given
     * @throws com.oakebase.platform.api.error.DomainException
     *         {@code ACCOUNTING.ALLOCATION_EXCEEDS_REMAINING_BALANCE} if {@code amount} is more
     *         than the invoice still owes — nothing is written in that case;
     *         {@code ACCOUNTING.ALREADY_REVERSED} if the invoice entry has itself been reversed
     */
    AllocationView allocate(UUID paymentJournalEntryId, UUID invoiceJournalEntryId,
                            UUID customerId, UUID supplierId, BigDecimal amount, UUID allocatedBy);
}
