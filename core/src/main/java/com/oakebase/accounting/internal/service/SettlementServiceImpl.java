package com.oakebase.accounting.internal.service;

import com.oakebase.accounting.api.command.SettlementCommand;
import com.oakebase.accounting.api.command.SettlementCommand.Application;
import com.oakebase.accounting.api.command.SettlementCommand.DocumentRef;
import com.oakebase.accounting.api.command.SettlementService;
import com.oakebase.accounting.api.view.AllocationView;
import com.oakebase.accounting.internal.domain.Allocation;
import com.oakebase.accounting.internal.persistence.AllocationRepository;
import com.oakebase.accounting.internal.service.OpenItemReader.Source;
import com.oakebase.accounting.internal.service.SettlementMatcher.Match;
import com.oakebase.accounting.internal.service.SettlementMatcher.Step;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;

import static com.oakebase.accounting.internal.error.AccountingError.ALLOCATION_ALREADY_UNAPPLIED;
import static com.oakebase.accounting.internal.error.AccountingError.ALLOCATION_DOCUMENT_NOT_FOUND;
import static com.oakebase.accounting.internal.error.AccountingError.ALLOCATION_NOT_FOUND;
import static com.oakebase.accounting.internal.error.AccountingError.ALREADY_REVERSED;

/**
 * The engine behind {@link SettlementService} (core plan 43, X3b): one command = one transaction, the matching delegated to
 * {@link SettlementMatcher}, the undo a row of its own. This class resolves documents to entries, takes the entry locks, and
 * owns the order the locks are taken in:
 *
 * <ol>
 *   <li>the involved journal <em>entries</em>, {@code FOR UPDATE}, in id order (one statement) - a reversal waits;</li>
 *   <li>the bills' open <em>lines</em>, then the settlement's, {@code FOR NO KEY UPDATE}, in id order within each (one
 *       statement each);</li>
 * </ol>
 *
 * and {@link #unapply} takes the match's two lines in the same bill-then-settlement order, so settling and undoing can never wait
 * for each other.
 */
@Service
@Transactional
class SettlementServiceImpl implements SettlementService {

    private final AllocationRepository allocations;
    private final OpenItemReader openItems;
    private final SettlementMatcher matcher;
    private final AuditLog audit;

    SettlementServiceImpl(AllocationRepository allocations, OpenItemReader openItems, SettlementMatcher matcher, AuditLog audit) {
        this.allocations = allocations;
        this.openItems = openItems;
        this.matcher = matcher;
        this.audit = audit;
    }

    @Override
    public List<AllocationView> settle(SettlementCommand command, UUID settledBy) {
        UUID organizationId = command.organizationId();

        Source settlement = source(organizationId, command.settlement());
        Map<DocumentRef, Source> sources = new LinkedHashMap<>();
        for (Application application : command.applications()) {
            sources.computeIfAbsent(application.bill(), ref -> source(organizationId, ref));
        }

        // Resolve every document to its entries, then lock them all at once (id order), then look for reversals under the lock.
        TreeSet<UUID> entryIds = new TreeSet<>();
        Map<DocumentRef, List<UUID>> entriesOf = new LinkedHashMap<>();
        entriesOf.put(command.settlement(), entriesOf(organizationId, command.settlement()));
        sources.keySet().forEach(ref -> entriesOf.put(ref, entriesOf(organizationId, ref)));
        entriesOf.values().forEach(entryIds::addAll);
        openItems.lockEntries(entryIds);
        for (Map.Entry<DocumentRef, List<UUID>> entry : entriesOf.entrySet()) {
            if (openItems.firstReversed(entry.getValue()).isPresent()) {
                throw new DomainException(ALREADY_REVERSED, "the entries of " + entry.getKey().sourceDocType() + " "
                        + entry.getKey().sourceDocId() + " have already been reversed and cannot be settled");
            }
        }

        List<Step> steps = new ArrayList<>();
        for (Application application : command.applications()) {
            steps.add(new Step(sources.get(application.bill()), application.amount()));
        }
        List<Match> made = matcher.match(command.partyType(), command.partyId(), settlement, steps, settledBy);

        List<Allocation> saved = allocations.saveAllAndFlush(made.stream().map(Match::allocation).toList());
        List<AllocationView> views = new ArrayList<>();
        for (int i = 0; i < saved.size(); i++) {
            views.add(new AllocationView(saved.get(i).getId(), made.get(i).settlementEntryId(), made.get(i).billEntryId(),
                    saved.get(i).getAmount(), saved.get(i).getAllocatedAt()));
        }
        return views;
    }

    @Override
    public AllocationView unapply(UUID organizationId, UUID allocationId, UUID unappliedBy) {
        Allocation origin = allocations.findByIdAndOrganizationId(allocationId, organizationId)
                .filter(found -> found.getKind() == Allocation.Kind.APPLY)
                .orElseThrow(() -> DomainException.notFound(ALLOCATION_NOT_FOUND, "allocation", allocationId));

        // Lock the two lines in the order settle() does - the bill's first - and only then ask whether the match was undone:
        // two racing undos meet here, and the second must see the first's row.
        boolean billIsDebit = origin.getPartyType().billIsDebit();
        openItems.lockLine(billIsDebit ? origin.getDebitLineId() : origin.getCreditLineId());
        openItems.lockLine(billIsDebit ? origin.getCreditLineId() : origin.getDebitLineId());
        if (allocations.existsByUnapplyOfId(origin.getId())) {
            throw DomainException.conflict(ALLOCATION_ALREADY_UNAPPLIED, "allocation " + origin.getId() + " has already been undone");
        }

        Allocation undo = allocations.saveAndFlush(Allocation.unapply(origin, unappliedBy));
        OpenItemReader.EntryPair entries = openItems.entriesOf(origin.getDebitLineId(), origin.getCreditLineId());
        UUID billEntry = billIsDebit ? entries.debitEntryId() : entries.creditEntryId();
        UUID settlementEntry = billIsDebit ? entries.creditEntryId() : entries.debitEntryId();

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("organizationId", origin.getOrganizationId().toString());
        detail.put("partyType", origin.getPartyType().name());
        detail.put("partyId", origin.getPartyId().toString());
        detail.put("amount", origin.getAmount().toPlainString());
        detail.put("billEntryId", billEntry.toString());
        detail.put("settlementEntryId", settlementEntry.toString());
        detail.put("stateBefore", "APPLIED");
        detail.put("stateAfter", "UNAPPLIED");
        detail.put("undoneBy", String.valueOf(unappliedBy));
        detail.put("undoId", undo.getId().toString());
        audit.record("ACCOUNTING.ALLOCATION_UNAPPLIED", "ALLOCATION", origin.getId(), detail);

        return new AllocationView(origin.getId(), settlementEntry, billEntry, origin.getAmount(), origin.getAllocatedAt());
    }

    private static Source source(UUID organizationId, DocumentRef ref) {
        return Source.ofDocument(organizationId, ref.sourceDocType(), ref.sourceDocId());
    }

    private List<UUID> entriesOf(UUID organizationId, DocumentRef ref) {
        List<UUID> ids = openItems.entryIdsOfDocument(organizationId, ref.sourceDocType(), ref.sourceDocId());
        if (ids.isEmpty()) {
            throw DomainException.notFound(ALLOCATION_DOCUMENT_NOT_FOUND, ref.sourceDocType(), ref.sourceDocId());
        }
        return ids;
    }
}
