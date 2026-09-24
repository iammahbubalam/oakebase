package com.oakebase.accounting.internal.service;

import com.oakebase.accounting.api.command.JournalCommand;
import com.oakebase.accounting.api.command.JournalLineCommand;
import com.oakebase.accounting.api.command.PostingService;
import com.oakebase.accounting.api.view.JournalEntryView;
import com.oakebase.accounting.api.view.JournalLineView;
import com.oakebase.accounting.internal.domain.FiscalPeriod;
import com.oakebase.accounting.internal.domain.JournalEntry;
import com.oakebase.accounting.internal.domain.JournalLine;
import com.oakebase.accounting.internal.domain.LedgerAccount;
import com.oakebase.accounting.internal.domain.PostingLine;
import com.oakebase.accounting.internal.persistence.FiscalPeriodRepository;
import com.oakebase.accounting.internal.persistence.JournalEntryRepository;
import com.oakebase.accounting.internal.persistence.LedgerAccountRepository;
import com.oakebase.accounting.internal.persistence.PaymentAllocationRepository;
import com.oakebase.organization.api.query.BranchQuery;
import com.oakebase.organization.api.query.OrganizationQuery;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.sequence.SequenceRef;
import com.oakebase.platform.api.sequence.SequenceService;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.oakebase.accounting.internal.error.AccountingError.ACCOUNT_ORGANIZATION_MISMATCH;
import static com.oakebase.accounting.internal.error.AccountingError.ALREADY_REVERSED;
import static com.oakebase.accounting.internal.error.AccountingError.ENTRY_HAS_ALLOCATIONS;
import static com.oakebase.accounting.internal.error.AccountingError.ENTRY_NOT_FOUND;
import static com.oakebase.accounting.internal.error.AccountingError.NO_PERIOD_FOR_DATE;
import static com.oakebase.accounting.internal.error.AccountingError.PERIOD_LOCK_TIMEOUT;

/**
 * The engine behind {@link PostingService}. Resolves and locks the fiscal period {@code occurredAt}
 * falls in, loads the accounts a line names, hands both to {@link JournalEntry#post} to validate
 * and build, allocates a gapless {@code entry_no} per fiscal year via {@link SequenceService}, and
 * writes the entry and its lines in one transaction.
 *
 * <p>No authorization check here — see the interface javadoc. {@link ManualJournalService} does
 * the {@code ACCOUNTING.POST} check and owns {@code Idempotency-Key} for the HTTP path;
 * {@code purchasing}/{@code sales} will have authorized their own document before calling.
 */
@Service
@Transactional
public class PostingServiceImpl implements PostingService {

    private static final String ENTRY_NO_SERIES = "JOURNAL_ENTRY";

    private final LedgerAccountRepository accounts;
    private final FiscalPeriodRepository periods;
    private final JournalEntryRepository entries;
    private final SequenceService sequences;
    private final OrganizationQuery organizations;
    private final BranchQuery branches;
    private final AuthorizationService authorization;
    private final JdbcTemplate jdbc;
    private final PaymentAllocationRepository allocations;

    PostingServiceImpl(LedgerAccountRepository accounts, FiscalPeriodRepository periods,
                       JournalEntryRepository entries, SequenceService sequences,
                       OrganizationQuery organizations, BranchQuery branches,
                       AuthorizationService authorization, JdbcTemplate jdbc,
                       PaymentAllocationRepository allocations) {
        this.accounts = accounts;
        this.periods = periods;
        this.entries = entries;
        this.sequences = sequences;
        this.organizations = organizations;
        this.branches = branches;
        this.authorization = authorization;
        this.jdbc = jdbc;
        this.allocations = allocations;
    }

    @Override
    public void requireOpenPeriod(UUID organizationId, Instant occurredAt) {
        resolvePeriod(organizationId, occurredAt).requireOpen();
    }

    @Override
    public JournalEntryView post(JournalCommand command) {
        FiscalPeriod period = resolvePeriod(command.organizationId(), command.occurredAt());
        requireValidBranch(command.organizationId(), command.branchId());
        List<PostingLine> lines = resolveLines(command.organizationId(), command.lines());

        JournalEntry entry = JournalEntry.post(command.organizationId(), command.branchId(), period,
                command.occurredAt(), command.sourceDocType(), command.sourceDocId(),
                command.memo(), allocateEntryNo(period), currentActor(), lines);
        return toView(entries.saveAndFlush(entry));
    }

    @Override
    public JournalEntryView reverse(UUID entryId, Instant occurredAt) {
        // Period locked BEFORE the entry row — module-auditor/definition-of-done-auditor, sixth
        // pass, live (deterministic blocker-connection reproduction): CustomerReceiptService's own
        // path to AllocationServiceImpl.allocate() locks the period first (via posting.post for the
        // receipt itself) and the invoice entry row second; this method used to do the reverse
        // (entry first, period second). Two racing callers on the same entry/period pair could
        // acquire in opposite orders and deadlock — correctly mapped to a retryable 503 by the
        // platform's own handler, but a routine race that should never have contended at all.
        // Resolved with an unlocked read first (this is the same organizationId findForUpdate below
        // would return; no lock needed to know which period to resolve), matching every other
        // period-then-entry caller in the codebase.
        //
        // The reversal's own entry_no is also allocated here, before the entry lock, rather than
        // where it naturally falls (as an argument to original.reverse(...) below) — not because a
        // live deadlock was found this way (it wasn't: period is the first lock on both this path
        // and the receipt path, and Postgres holds a lock for the life of the transaction, so
        // whichever side wins the period lock necessarily finishes — commits or throws — before the
        // loser can proceed to want anything else that side holds; a shared first lock, held to
        // commit, rules out a cycle between exactly these two callers regardless of what either does
        // afterward). Kept anyway as defense-in-depth against a THIRD caller that doesn't share
        // period as its own first lock — moving this earlier costs nothing: if anything after this
        // throws, the whole transaction rolls back, undoing the sequence advance too, so gaplessness
        // never depended on doing this last.
        UUID organizationId = entries.findOrganizationIdById(entryId)
                .orElseThrow(() -> DomainException.notFound(ENTRY_NOT_FOUND, "journal entry", entryId));
        FiscalPeriod period = resolvePeriod(organizationId, occurredAt);
        String reversalEntryNo = allocateEntryNo(period);
        // module-auditor HIGH, plan 13: findForUpdate, not findById — this entry is the exact row
        // AllocationServiceImpl.allocate() locks before deciding whether a payment can settle it.
        // Without the same lock here, a reverse and an allocate racing this entry could each pass
        // the other's existence check before either commits, leaving an entry both reversed and
        // allocated — the precise state ENTRY_HAS_ALLOCATIONS/ALREADY_REVERSED each exist to forbid.
        JournalEntry original = entries.findForUpdate(entryId)
                .orElseThrow(() -> DomainException.notFound(ENTRY_NOT_FOUND, "journal entry", entryId));
        // Plan 13: once a payment_allocation row references this entry — as the invoice being paid,
        // or as the payment itself — reversing it is refused outright. A partially/fully paid
        // invoice reversed out from under its own payment (or vice versa) is a real inconsistency
        // this generic, document-agnostic endpoint has no way to unwind correctly; the fix is a
        // manual adjusting entry, the same shape purchasing already uses for GOODS_RECEIPT_ALREADY_INVOICED.
        if (allocations.existsByPaymentJournalEntryIdOrInvoiceJournalEntryId(entryId, entryId)) {
            throw new DomainException(ENTRY_HAS_ALLOCATIONS,
                    "entry " + original.getEntryNo() + " has a payment allocated against it and "
                            + "cannot be reversed");
        }
        if (entries.existsByReversalOfId(entryId)) {
            throw alreadyReversed(original);
        }
        JournalEntry mirror = original.reverse(period, occurredAt, reversalEntryNo, currentActor());
        try {
            return toView(entries.saveAndFlush(mirror));
        } catch (DataIntegrityViolationException e) {
            // existsByReversalOfId above is read-then-write with no lock; two concurrent reverses
            // of the same entry can both pass it. journal_entry_reversal_once_idx is the database
            // twin — translate the loser's generic constraint violation into ALREADY_REVERSED
            // instead of letting it surface as COMMON.VALIDATION_FAILED.
            String message = e.getMostSpecificCause().getMessage();
            if (message != null && message.contains("journal_entry_reversal_once_idx")) {
                throw alreadyReversed(original);
            }
            throw e;
        }
    }

    private static DomainException alreadyReversed(JournalEntry original) {
        return new DomainException(ALREADY_REVERSED,
                "entry " + original.getEntryNo() + " has already been reversed");
    }

    /** {@code branchId} is a plain uuid (rule 4) — trusted from nowhere else; confirm it is an
     *  active branch of the entry's own organization before it is stamped onto an append-only row. */
    private void requireValidBranch(UUID organizationId, UUID branchId) {
        if (branchId == null) {
            return;
        }
        boolean sameOrgAndActive = branches.findById(branchId)
                .filter(b -> organizationId.equals(b.organizationId()))
                .filter(b -> branches.existsAndActive(branchId))
                .isPresent();
        if (!sameOrgAndActive) {
            throw new DomainException(ACCOUNT_ORGANIZATION_MISMATCH,
                    "branch " + branchId + " does not belong to organization " + organizationId
                            + ", or is archived");
        }
    }

    private static final String GET_LOCK_TIMEOUT = "SELECT current_setting('lock_timeout')";
    private static final String SET_LOCK_TIMEOUT = "SELECT set_config('lock_timeout', ?, true)";

    private FiscalPeriod resolvePeriod(UUID organizationId, Instant occurredAt) {
        LocalDate date = occurredAt.atZone(organizations.timezoneOf(organizationId)).toLocalDate();
        // Bound the FOR UPDATE wait below — without this, a stalled posting transaction (a slow
        // downstream call, a paused debugger, a stray manual session) blocks every other post for
        // this (organization, fiscal-year) indefinitely, since entry_no numbering is deliberately
        // serialised for gaplessness.
        //
        // Captured and restored, not left to "revert at commit" — module-auditor, fifth pass, live:
        // that was the exact reasoning round 3 already disproved for the identical pattern in
        // platform.SequenceServiceImpl (SET LOCAL lasts until the transaction ends, not the next
        // statement), and this second, separate copy of the same bug was missed when that one was
        // fixed. Every lock wait later in a posting transaction — including, for QuickSaleService,
        // every stock/reservation/sequence lock the rest of the order-to-cash chain takes after the
        // first posting — inherited a 5-second ceiling instead of the real one (10s in prod). Fixed
        // the same way: capture the value in effect before narrowing it, restore that exact value
        // once the period row is locked, via set_config rather than string-concatenating a bare
        // SET LOCAL.
        String previousLockTimeout = jdbc.queryForObject(GET_LOCK_TIMEOUT, String.class);
        jdbc.execute("SET LOCAL lock_timeout = '5s'");
        try {
            FiscalPeriod period = periods.lockForOrganizationAndDate(organizationId, date)
                    .orElseThrow(() -> new DomainException(NO_PERIOD_FOR_DATE,
                            "no fiscal period covers " + date + " for organization " + organizationId));
            // PERIOD_CLOSED is raised by FiscalPeriod.requireOpen once the caller has the locked period.
            jdbc.queryForObject(SET_LOCK_TIMEOUT, String.class, previousLockTimeout);
            return period;
        } catch (DataAccessException e) {
            String message = e.getMostSpecificCause().getMessage();
            if (message != null && message.toLowerCase(java.util.Locale.ROOT).contains("lock timeout")) {
                throw new DomainException(PERIOD_LOCK_TIMEOUT,
                        "timed out waiting for the fiscal period covering " + date
                                + " for organization " + organizationId);
            }
            throw e;
        }
    }

    private List<PostingLine> resolveLines(UUID organizationId, List<JournalLineCommand> lines) {
        if (lines == null || lines.isEmpty()) {
            // JournalEntry.post raises JOURNAL_TOO_FEW_LINES; keep the null-safe path here.
            return List.of();
        }
        List<UUID> ids = lines.stream().map(l -> l.accountId()).distinct().toList();
        Map<UUID, LedgerAccount> byId = accounts.findAllById(ids).stream()
                .collect(Collectors.toMap(a -> a.getId(), Function.identity()));
        return lines.stream()
                .map(line -> new PostingLine(
                        requireAccount(byId, line.accountId(), organizationId),
                        line.debit(), line.credit(), line.customerId(), line.supplierId(),
                        line.projectId(), line.costCenterId(), line.dimensions(), line.description()))
                .toList();
    }

    private static LedgerAccount requireAccount(Map<UUID, LedgerAccount> byId, UUID accountId,
                                                UUID organizationId) {
        LedgerAccount account = byId.get(accountId);
        if (account == null) {
            // A nonexistent id and a real account in another org are reported the same way.
            throw new DomainException(ACCOUNT_ORGANIZATION_MISMATCH,
                    "account " + accountId + " does not belong to organization " + organizationId);
        }
        return account;
    }

    private String allocateEntryNo(FiscalPeriod period) {
        String label = period.getFiscalYear().getLabel();
        UUID scopeId = period.getFiscalYear().getOrganizationId();
        String prefix = "JE-" + period.getFiscalYear().getStartsOn().getYear() + "-";
        return sequences.next(new SequenceRef(scopeId, ENTRY_NO_SERIES, label, prefix));
    }

    private UUID currentActor() {
        return authorization.current().id();
    }

    static JournalEntryView toView(JournalEntry entry) {
        return new JournalEntryView(
                entry.getId(),
                entry.getEntryNo(),
                entry.getOrganizationId(),
                entry.getBranchId(),
                entry.getFiscalPeriodId(),
                entry.getOccurredAt(),
                entry.getSourceDocType(),
                entry.getSourceDocId(),
                entry.getReversalOfId(),
                entry.getMemo(),
                entry.getCreatedAt(),
                entry.getLines().stream().map(PostingServiceImpl::toView).toList());
    }

    private static JournalLineView toView(JournalLine line) {
        return new JournalLineView(
                line.getId(),
                line.getLineNo(),
                line.getAccountId(),
                line.getDebit(),
                line.getCredit(),
                line.getCurrencyCode(),
                line.getCustomerId(),
                line.getSupplierId(),
                line.getProjectId(),
                line.getCostCenterId(),
                line.getDimensions(),
                line.getDescription());
    }
}
