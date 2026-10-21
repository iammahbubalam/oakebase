package com.oakebase.accounting.api.command;

import com.oakebase.accounting.api.view.AllocationView;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Settles one payment against one invoice/purchase, by amount (core plan 43, X3): the payment's money is matched, line by
 * line, against what the invoice still has open. {@code purchasing}'s {@code SupplierPaymentService} and {@code sales}'
 * {@code CustomerReceiptService} call this right after {@link PostingService#post} returns the payment's own journal
 * entry - never from inside {@code PostingService.post} itself, which stays generic and knows nothing about receivable and
 * payable settlement.
 *
 * <p>Not authorization-checked: a module-to-module contract, the caller has already authorized its own document
 * (spec §12.2).
 *
 * <p>One payment against one invoice, named by journal entry. For one payment against several bills, or to take a match back,
 * see {@link SettlementService}; both write the same matches.
 */
public interface PaymentAllocationService {

    /**
     * Locks {@code invoiceJournalEntryId} and the lines being matched, computes what the invoice still has open (its
     * receivable or payable lines on the control account that name the given party - not every party-tagged line the entry
     * happens to carry, since nothing stops a document from naming more than one party's line on the same entry - minus
     * what is already matched), and matches {@code amount} of it with the same amount of the payment's own lines for that
     * party, in line order.
     *
     * <p>Exactly one of {@code customerId}/{@code supplierId} must be non-null - a customer receipt settling a sales invoice
     * passes {@code customerId}; a supplier payment settling a purchase passes {@code supplierId}. A reversed invoice, a
     * reversed payment and a reversal's mirror are not open items and settle nothing.
     *
     * @return one {@link AllocationView} per match written, oldest first: an invoice with one line for the party (every
     *         document the system posts today) gets exactly one; the amounts add up to {@code amount}
     * @throws IllegalArgumentException if not exactly one of {@code customerId}/{@code supplierId} is given, if
     *         {@code amount} is not positive, or if the payment and the invoice are the same entry
     * @throws com.oakebase.platform.api.error.DomainException
     *         {@code ACCOUNTING.ALLOCATION_EXCEEDS_REMAINING_BALANCE} if {@code amount} is more than the invoice still has
     *         open; {@code ACCOUNTING.ALLOCATION_EXCEEDS_OPEN} if it is more than the payment's own entry carries for the
     *         party; {@code ACCOUNTING.ALREADY_REVERSED} if either entry has been reversed - nothing is written in any of
     *         these cases
     */
    List<AllocationView> allocate(UUID paymentJournalEntryId, UUID invoiceJournalEntryId,
                                  UUID customerId, UUID supplierId, BigDecimal amount, UUID allocatedBy);
}
