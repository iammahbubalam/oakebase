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
                                   BigDecimal amount, UUID allocatedBy) {
        JournalEntry invoiceEntry = entries.findForUpdate(invoiceJournalEntryId)
                .orElseThrow(() -> new IllegalStateException(
                        "invoice journal entry " + invoiceJournalEntryId + " vanished between "
                                + "resolution and allocation"));

        // Only the AP_CONTROL line of a document carries a supplierId tag (JournalLineCommand's own
        // contract: at most one of customerId/supplierId, and only the control-account line ever
        // gets one) — isolating it this way needs no join to accounting.account for its role.
        BigDecimal originalCredit = invoiceEntry.getLines().stream()
                .filter(line -> line.getSupplierId() != null)
                .map(JournalLine::getCredit)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal alreadyAllocated = allocations.sumAllocatedTo(invoiceJournalEntryId);
        BigDecimal remaining = originalCredit.subtract(alreadyAllocated);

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
