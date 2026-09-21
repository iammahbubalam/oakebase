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
     * Locks {@code invoiceJournalEntryId}, computes what it still owes (its own original AP-credit
     * amount minus everything already allocated against it), and settles {@code amount} of it.
     *
     * @throws com.oakebase.platform.api.error.DomainException
     *         {@code ACCOUNTING.ALLOCATION_EXCEEDS_REMAINING_BALANCE} if {@code amount} is more
     *         than the invoice still owes — nothing is written in that case
     */
    AllocationView allocate(UUID paymentJournalEntryId, UUID invoiceJournalEntryId,
                            BigDecimal amount, UUID allocatedBy);
}
