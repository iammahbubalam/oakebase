package com.oakebase.accounting.internal.service;

import com.oakebase.accounting.api.command.PaymentAllocationService;
import com.oakebase.accounting.api.type.PartyType;
import com.oakebase.accounting.api.view.AllocationView;
import com.oakebase.accounting.internal.domain.Allocation;
import com.oakebase.accounting.internal.persistence.AllocationRepository;
import com.oakebase.accounting.internal.service.OpenItemReader.Source;
import com.oakebase.accounting.internal.service.SettlementMatcher.Match;
import com.oakebase.accounting.internal.service.SettlementMatcher.Step;
import com.oakebase.platform.api.error.DomainException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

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

    private final AllocationRepository allocations;
    private final OpenItemReader openItems;
    private final SettlementMatcher matcher;

    AllocationServiceImpl(AllocationRepository allocations, OpenItemReader openItems, SettlementMatcher matcher) {
        this.allocations = allocations;
        this.openItems = openItems;
        this.matcher = matcher;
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

        // Lock both entries (FOR UPDATE, id order): a reversal of either takes the same lock before it looks for allocations.
        List<UUID> locked = openItems.lockEntries(List.of(paymentJournalEntryId, invoiceJournalEntryId));
        if (!locked.contains(invoiceJournalEntryId)) {
            throw new IllegalStateException(
                    "invoice journal entry " + invoiceJournalEntryId + " vanished between resolution and allocation");
        }

        // module-auditor CRITICAL, plan 13: a reversed entry's receivable / payable is void, but nothing before this said
        // so - a payment could still be recorded against a cancelled purchase, driving AP_CONTROL to a debit balance for
        // money that left the bank with no real payable behind it. Locked above, so this also closes the race against
        // PostingServiceImpl.reverse(), which takes the same row lock before its own check.
        if (openItems.firstReversed(List.of(invoiceJournalEntryId)).isPresent()) {
            throw new DomainException(ALREADY_REVERSED,
                    "invoice entry " + invoiceJournalEntryId + " has already been reversed and "
                            + "cannot be paid");
        }
        if (openItems.firstReversed(List.of(paymentJournalEntryId)).isPresent()) {
            throw new DomainException(ALREADY_REVERSED,
                    "payment entry " + paymentJournalEntryId + " has already been reversed and settles nothing");
        }

        List<Match> made = matcher.match(partyType, partyId, Source.ofEntry(paymentJournalEntryId),
                List.of(new Step(Source.ofEntry(invoiceJournalEntryId), amount)), allocatedBy);
        List<Allocation> saved = allocations.saveAllAndFlush(made.stream().map(Match::allocation).toList());
        List<AllocationView> views = new ArrayList<>();
        for (int i = 0; i < saved.size(); i++) {
            views.add(new AllocationView(saved.get(i).getId(), made.get(i).settlementEntryId(), made.get(i).billEntryId(),
                    saved.get(i).getAmount(), saved.get(i).getAllocatedAt()));
        }
        return views;
    }
}
