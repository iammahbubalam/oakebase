package com.oakebase.accounting.internal.service;

import com.oakebase.accounting.api.command.PaymentAllocationService;
import com.oakebase.accounting.api.view.AllocationView;
import com.oakebase.accounting.internal.domain.JournalEntry;
import com.oakebase.accounting.internal.domain.JournalLine;
import com.oakebase.accounting.internal.domain.PaymentAllocation;
import com.oakebase.accounting.internal.persistence.JournalEntryRepository;
import com.oakebase.accounting.internal.persistence.PaymentAllocationRepository;
import com.oakebase.platform.api.error.DomainException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

import static com.oakebase.accounting.internal.error.AccountingError.ALLOCATION_EXCEEDS_REMAINING_BALANCE;
import static com.oakebase.accounting.internal.error.AccountingError.ALREADY_REVERSED;

/** The engine behind {@link PaymentAllocationService}. */
@Service
@Transactional
class AllocationServiceImpl implements PaymentAllocationService {

    private final JournalEntryRepository entries;
    private final PaymentAllocationRepository allocations;

    AllocationServiceImpl(JournalEntryRepository entries, PaymentAllocationRepository allocations) {
        this.entries = entries;
        this.allocations = allocations;
    }

    @Override
    public AllocationView allocate(UUID paymentJournalEntryId, UUID invoiceJournalEntryId,
                                   UUID customerId, UUID supplierId, BigDecimal amount, UUID allocatedBy) {
        if ((customerId == null) == (supplierId == null)) {
            throw new IllegalArgumentException(
                    "exactly one of customerId/supplierId must be given, not " + customerId
                            + "/" + supplierId);
        }
        JournalEntry invoiceEntry = entries.findForUpdate(invoiceJournalEntryId)
                .orElseThrow(() -> new IllegalStateException(
                        "invoice journal entry " + invoiceJournalEntryId + " vanished between "
                                + "resolution and allocation"));

        // module-auditor CRITICAL, plan 13: a reversed entry's AP credit is void, but nothing before
        // this said so — a payment could still be recorded against a cancelled purchase, driving
        // AP_CONTROL to a debit balance for money that left the bank with no real payable behind it.
        // Locked under the same findForUpdate above, so this also closes the race against
        // PostingServiceImpl.reverse() once that method takes the same row lock before its own check.
        if (entries.existsByReversalOfId(invoiceJournalEntryId)) {
            throw new DomainException(ALREADY_REVERSED,
                    "invoice entry " + invoiceJournalEntryId + " has already been reversed and "
                            + "cannot be paid");
        }

        // Filtered to the line tagged with THIS partner, not "any partner-tagged line the entry
        // has" — module-auditor: nothing enforces that a document names only one partner's line on
        // one entry, so the looser filter would let a payment for one partner consume the balance a
        // line for a different partner carried on the same entry. AR_CONTROL is debit-normal (a
        // sales invoice debits it), AP_CONTROL is credit-normal (a purchase invoice credits it) —
        // plan 14 generalizes this from the AP-only original by summing whichever side matches.
        BigDecimal originalAmount = customerId != null
                ? invoiceEntry.getLines().stream()
                        .filter(line -> customerId.equals(line.getCustomerId()))
                        .map(JournalLine::getDebit)
                        .reduce(BigDecimal.ZERO, BigDecimal::add)
                : invoiceEntry.getLines().stream()
                        .filter(line -> supplierId.equals(line.getSupplierId()))
                        .map(JournalLine::getCredit)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal alreadyAllocated = allocations.sumAllocatedTo(invoiceJournalEntryId);
        BigDecimal remaining = originalAmount.subtract(alreadyAllocated);

        if (amount.compareTo(remaining) > 0) {
            throw DomainException.conflict(ALLOCATION_EXCEEDS_REMAINING_BALANCE,
                    "payment of " + amount + " exceeds the " + remaining + " this invoice still owes");
        }

        PaymentAllocation saved = allocations.saveAndFlush(
                PaymentAllocation.allocate(paymentJournalEntryId, invoiceJournalEntryId, amount, allocatedBy));
        return new AllocationView(saved.getId(), saved.getPaymentJournalEntryId(),
                saved.getInvoiceJournalEntryId(), saved.getAmount(), saved.getAllocatedAt());
    }
}
