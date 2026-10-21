package com.oakebase.accounting.internal.service;

import com.oakebase.accounting.api.type.PartyType;
import com.oakebase.accounting.internal.domain.Allocation;
import com.oakebase.accounting.internal.domain.OpenItem;
import com.oakebase.accounting.internal.service.OpenItemReader.Source;
import com.oakebase.platform.api.error.DomainException;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.oakebase.accounting.internal.error.AccountingError.ALLOCATION_EXCEEDS_OPEN;
import static com.oakebase.accounting.internal.error.AccountingError.ALLOCATION_EXCEEDS_REMAINING_BALANCE;

/**
 * The matching itself (core plan 43, X3), shared by both ways in ({@code PaymentAllocationService}, by entry, and
 * {@code SettlementService}, by document): locks what is to be matched, reads what is open, checks the whole request and
 * only then plans the {@link Allocation}s. It writes nothing - the caller saves what comes back in its own transaction - and it
 * checks nothing about the entries themselves (existence, reversal): that is the caller's, which knows how it named them.
 *
 * <p>Joins the caller's transaction; the locks are held until it ends.
 */
@Component
class SettlementMatcher {

    /** Apply {@code amount} of the settlement to one bill. */
    record Step(Source bill, BigDecimal amount) {
    }

    /** One planned allocation and the entries its two lines sit in (so a caller can name what was matched). */
    record Match(Allocation allocation, UUID billEntryId, UUID settlementEntryId) {
    }

    private final OpenItemReader openItems;

    SettlementMatcher(OpenItemReader openItems) {
        this.openItems = openItems;
    }

    /**
     * @throws DomainException {@code ALLOCATION_EXCEEDS_REMAINING_BALANCE} if the steps name more for a bill than it has open;
     *                         {@code ALLOCATION_EXCEEDS_OPEN} if their total is more than the settlement has open
     */
    List<Match> match(PartyType partyType, UUID partyId, Source settlement, List<Step> steps, UUID allocatedBy) {
        boolean billIsDebit = partyType.billIsDebit();

        // Filtered to the lines of THIS party on the control account, not "any partner-tagged line the entry has" -
        // module-auditor: nothing enforces that a document names only one partner's line on one entry, so a looser filter
        // would let a payment for one party consume the balance a line for another carried on the same entry.
        // Lock first (bills, then the settlement - always this order), then read: the figures below must include what a
        // writer we waited for has committed.
        LinkedHashSet<Source> billSources = new LinkedHashSet<>();
        steps.forEach(step -> billSources.add(step.bill()));
        openItems.lockItems(billSources, partyType, partyId, billIsDebit);
        openItems.lockItems(List.of(settlement), partyType, partyId, !billIsDebit);

        Map<Source, List<OpenItem>> bills = new LinkedHashMap<>();
        for (Source source : billSources) {
            bills.put(source, new ArrayList<>(openItems.itemsOf(source, partyType, partyId, billIsDebit)));
        }
        List<OpenItem> settlements = new ArrayList<>(openItems.itemsOf(settlement, partyType, partyId, !billIsDebit));

        Map<Source, BigDecimal> wanted = new LinkedHashMap<>();
        BigDecimal total = BigDecimal.ZERO;
        for (Step step : steps) {
            wanted.merge(step.bill(), step.amount(), BigDecimal::add);
            total = total.add(step.amount());
        }
        for (Map.Entry<Source, BigDecimal> entry : wanted.entrySet()) {
            List<OpenItem> items = bills.get(entry.getKey());
            BigDecimal remaining = OpenItemReader.totalOpen(items);
            if (entry.getValue().compareTo(remaining) > 0) {
                throw DomainException.conflict(ALLOCATION_EXCEEDS_REMAINING_BALANCE,
                        "payment of " + entry.getValue() + " exceeds the " + remaining + " this invoice still owes"
                                + (items.isEmpty() ? " (it has no " + partyType.controlRole() + " line for this party)" : ""));
            }
        }
        BigDecimal available = OpenItemReader.totalOpen(settlements);
        if (total.compareTo(available) > 0) {
            throw DomainException.conflict(ALLOCATION_EXCEEDS_OPEN,
                    "payment of " + total + " is more than the " + available + " its own journal entry carries for this party");
        }

        List<Match> made = new ArrayList<>();
        for (Step step : steps) {
            List<OpenItem> items = bills.get(step.bill());
            BigDecimal left = step.amount();
            for (int b = 0; b < items.size() && left.signum() > 0; b++) {
                for (int s = 0; s < settlements.size() && left.signum() > 0; s++) {
                    OpenItem bill = items.get(b);
                    OpenItem money = settlements.get(s);
                    BigDecimal piece = left.min(bill.open()).min(money.open());
                    if (piece.signum() <= 0) {
                        continue;
                    }
                    Allocation allocation = billIsDebit
                            ? Allocation.apply(bill, money, piece, allocatedBy)
                            : Allocation.apply(money, bill, piece, allocatedBy);
                    made.add(new Match(allocation, bill.entryId(), money.entryId()));
                    items.set(b, bill.after(piece));
                    settlements.set(s, money.after(piece));
                    left = left.subtract(piece);
                }
            }
        }
        return made;
    }
}
