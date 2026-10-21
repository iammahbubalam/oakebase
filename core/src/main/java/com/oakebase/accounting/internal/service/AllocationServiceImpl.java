package com.oakebase.accounting.internal.service;

import com.oakebase.accounting.api.command.PaymentAllocationService;
import com.oakebase.accounting.api.type.PartyType;
import com.oakebase.accounting.api.view.AllocationView;
import com.oakebase.accounting.internal.domain.Allocation;
import com.oakebase.accounting.internal.domain.OpenItem;
import com.oakebase.accounting.internal.persistence.AllocationRepository;
import com.oakebase.accounting.internal.persistence.JournalEntryRepository;
import com.oakebase.platform.api.error.DomainException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.oakebase.accounting.internal.error.AccountingError.ALLOCATION_EXCEEDS_OPEN;
import static com.oakebase.accounting.internal.error.AccountingError.ALLOCATION_EXCEEDS_REMAINING_BALANCE;
import static com.oakebase.accounting.internal.error.AccountingError.ALREADY_REVERSED;

/**
 * The engine behind {@link PaymentAllocationService}: matches a payment's money against an invoice's open items (core
 * plan 43, X3). A payment and an invoice are each one or more journal lines of the party on the control account; this
 * walks them in line order and writes one {@link Allocation} per pair it matches - in practice one invoice line against one
 * payment line, one row.
 *
 * <p>Explicit only: it matches what the caller asked for, the amount the caller named, and never anything else.
 */
@Service
@Transactional
class AllocationServiceImpl implements PaymentAllocationService {

    private final JournalEntryRepository entries;
    private final AllocationRepository allocations;
    private final OpenItemReader openItems;

    AllocationServiceImpl(JournalEntryRepository entries, AllocationRepository allocations, OpenItemReader openItems) {
        this.entries = entries;
        this.allocations = allocations;
        this.openItems = openItems;
    }

    @Override
    public List<AllocationView> allocate(UUID paymentJournalEntryId, UUID invoiceJournalEntryId,
                                         UUID customerId, UUID supplierId, BigDecimal amount, UUID allocatedBy) {
        if ((customerId == null) == (supplierId == null)) {
            throw new IllegalArgumentException(
                    "exactly one of customerId/supplierId must be given, not " + customerId
                            + "/" + supplierId);
        }
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("amount must be positive");
        }
        if (paymentJournalEntryId.equals(invoiceJournalEntryId)) {
            throw new IllegalArgumentException("a payment cannot settle itself");
        }
        PartyType partyType = customerId != null ? PartyType.CUSTOMER : PartyType.SUPPLIER;
        UUID partyId = customerId != null ? customerId : supplierId;

        entries.findForUpdate(invoiceJournalEntryId)
                .orElseThrow(() -> new IllegalStateException(
                        "invoice journal entry " + invoiceJournalEntryId + " vanished between "
                                + "resolution and allocation"));

        // module-auditor CRITICAL, plan 13: a reversed entry's receivable / payable is void, but nothing before this said
        // so - a payment could still be recorded against a cancelled purchase, driving AP_CONTROL to a debit balance for
        // money that left the bank with no real payable behind it. Locked under the same findForUpdate above, so this
        // also closes the race against PostingServiceImpl.reverse(), which takes the same row lock before its own check.
        if (entries.existsByReversalOfId(invoiceJournalEntryId)) {
            throw new DomainException(ALREADY_REVERSED,
                    "invoice entry " + invoiceJournalEntryId + " has already been reversed and "
                            + "cannot be paid");
        }
        if (entries.existsByReversalOfId(paymentJournalEntryId)) {
            throw new DomainException(ALREADY_REVERSED,
                    "payment entry " + paymentJournalEntryId + " has already been reversed and settles nothing");
        }

        // Filtered to the lines of THIS party on the control account, not "any partner-tagged line the entry has" -
        // module-auditor: nothing enforces that a document names only one partner's line on one entry, so a looser
        // filter would let a payment for one party consume the balance a line for another carried on the same entry.
        // Lock first, then read: the figures below must include what a writer we waited for has committed.
        boolean billIsDebit = partyType.billIsDebit();
        openItems.lockItemsOfEntry(invoiceJournalEntryId, partyType, partyId, billIsDebit);
        openItems.lockItemsOfEntry(paymentJournalEntryId, partyType, partyId, !billIsDebit);
        List<OpenItem> bills = new ArrayList<>(openItems.itemsOfEntry(invoiceJournalEntryId, partyType, partyId, billIsDebit));
        List<OpenItem> settlements = new ArrayList<>(openItems.itemsOfEntry(paymentJournalEntryId, partyType, partyId, !billIsDebit));

        BigDecimal remaining = OpenItemReader.totalOpen(bills);
        if (amount.compareTo(remaining) > 0) {
            throw DomainException.conflict(ALLOCATION_EXCEEDS_REMAINING_BALANCE,
                    "payment of " + amount + " exceeds the " + remaining + " this invoice still owes"
                            + (bills.isEmpty() ? " (it has no " + partyType.controlRole() + " line for this party)" : ""));
        }
        if (amount.compareTo(OpenItemReader.totalOpen(settlements)) > 0) {
            throw DomainException.conflict(ALLOCATION_EXCEEDS_OPEN,
                    "payment of " + amount + " is more than the " + OpenItemReader.totalOpen(settlements)
                            + " its own journal entry carries for this party");
        }

        List<Allocation> made = new ArrayList<>();
        BigDecimal left = amount;
        for (int b = 0; b < bills.size() && left.signum() > 0; b++) {
            for (int s = 0; s < settlements.size() && left.signum() > 0; s++) {
                BigDecimal piece = left.min(bills.get(b).open()).min(settlements.get(s).open());
                if (piece.signum() <= 0) {
                    continue;
                }
                OpenItem bill = bills.get(b);
                OpenItem settlement = settlements.get(s);
                made.add(billIsDebit
                        ? Allocation.apply(bill, settlement, piece, allocatedBy)
                        : Allocation.apply(settlement, bill, piece, allocatedBy));
                bills.set(b, bill.after(piece));
                settlements.set(s, settlement.after(piece));
                left = left.subtract(piece);
            }
        }
        return allocations.saveAllAndFlush(made).stream()
                .map(saved -> new AllocationView(saved.getId(), paymentJournalEntryId, invoiceJournalEntryId, saved.getAmount(),
                        saved.getAllocatedAt()))
                .toList();
    }
}
