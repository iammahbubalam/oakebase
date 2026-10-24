package com.oakebase.accounting.internal.service;

import com.oakebase.accounting.api.view.JournalEntryView;
import com.oakebase.accounting.api.view.JournalLineView;
import com.oakebase.accounting.internal.domain.JournalEntry;
import com.oakebase.accounting.internal.domain.JournalLine;
import com.oakebase.accounting.internal.domain.LedgerAccount;
import com.oakebase.accounting.internal.persistence.LedgerAccountRepository;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The one place a {@link JournalEntryView} is built — with each line's account code and name
 * (core plan 18e-3), resolved for a whole entry or page with one account query, so a list of 50
 * entries does not look accounts up line by line. The current code and name, for display.
 */
@Component
class JournalViews {

    private final LedgerAccountRepository accounts;

    JournalViews(LedgerAccountRepository accounts) {
        this.accounts = accounts;
    }

    JournalEntryView of(JournalEntry entry) {
        return of(List.of(entry)).getFirst();
    }

    List<JournalEntryView> of(List<JournalEntry> page) {
        Set<UUID> accountIds = page.stream().flatMap(e -> e.getLines().stream())
                .map(JournalLine::getAccountId).collect(Collectors.toSet());
        Map<UUID, LedgerAccount> byId = new HashMap<>();
        if (!accountIds.isEmpty()) {
            accounts.findAllById(accountIds).forEach(a -> byId.put(a.getId(), a));
        }
        return page.stream().map(entry -> toView(entry, byId)).toList();
    }

    private static JournalEntryView toView(JournalEntry entry, Map<UUID, LedgerAccount> accounts) {
        return new JournalEntryView(
                entry.getId(),
                entry.getEntryNo(),
                entry.getOrganizationId(),
                entry.getFiscalPeriodId(),
                entry.getOccurredAt(),
                entry.getSourceDocType(),
                entry.getEntryKind(),
                entry.getSourceDocId(),
                entry.getReversalOfId(),
                entry.getMemo(),
                entry.getCreatedAt(),
                entry.getCreatedBy(),
                entry.getLines().stream().map(line -> toView(line, accounts)).toList());
    }

    /** Accounts are archived, never deleted, and a line cannot exist without one (FK): a missing
     *  account here is a data-integrity fault, not a display gap. */
    private static JournalLineView toView(JournalLine line, Map<UUID, LedgerAccount> accounts) {
        LedgerAccount account = accounts.get(line.getAccountId());
        if (account == null) {
            throw new IllegalStateException("journal line " + line.getId() + " references missing account "
                    + line.getAccountId());
        }
        return new JournalLineView(
                line.getId(),
                line.getLineNo(),
                line.getAccountId(),
                account.getCode(),
                account.getName(),
                line.getDebit(),
                line.getCredit(),
                line.getCurrencyCode(),
                line.getCustomerId(),
                line.getSupplierId(),
                line.getProjectId(),
                line.getLocationId(),
                line.getOrgUnitId(),
                line.getDimensions(),
                line.getDescription(),
                line.getDeterminationRuleId(),
                line.getDueOn());
    }
}
