package com.oakebase.accounting.internal.service;

import com.oakebase.accounting.api.command.JournalLineCommand;
import com.oakebase.accounting.api.command.PostingService;
import com.oakebase.accounting.api.type.SourceDocType;
import com.oakebase.accounting.api.view.JournalEntryView;
import com.oakebase.accounting.internal.domain.JournalEntry;
import com.oakebase.accounting.internal.domain.LedgerAccount;
import com.oakebase.accounting.internal.permission.AccountingPermission;
import com.oakebase.accounting.internal.persistence.JournalEntryRepository;
import com.oakebase.accounting.internal.persistence.LedgerAccountRepository;
import com.oakebase.accounting.internal.service.command.ManualJournalCommand;
import com.oakebase.organization.api.query.OrgUnitQuery;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.jdbc.DocumentKeyset;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.platform.api.web.Cursor;
import com.oakebase.platform.api.web.CursorPage;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.oakebase.accounting.internal.error.AccountingError.ENTRY_NOT_FOUND;
import static com.oakebase.accounting.internal.error.AccountingError.ENTRY_OWNED_BY_DOCUMENT;

/**
 * The HTTP boundary for manual journal entries — the {@code ACCOUNTING.POST} check and
 * {@code Idempotency-Key} (rule 13) that {@link PostingService} deliberately does not do, wrapped
 * around the same engine {@code purchasing}/{@code sales} will call directly. Read shape
 * (404-not-403, audit on denial) matches {@code AccountService}.
 */
@Service
@Transactional(readOnly = true)
public class ManualJournalService {

    private final PostingService posting;
    private final IdempotencyGuard idempotency;
    private final AuthorizationService authorization;
    private final JournalEntryRepository entries;
    private final AuditLog audit;

    private final JournalViews views;
    private final JdbcTemplate jdbc;
    private final OrgUnitQuery orgUnits;
    private final LedgerAccountRepository accounts;

    ManualJournalService(PostingService posting, IdempotencyGuard idempotency,
                         AuthorizationService authorization, JournalEntryRepository entries,
                         AuditLog audit, JournalViews views, JdbcTemplate jdbc, OrgUnitQuery orgUnits,
                         LedgerAccountRepository accounts) {
        this.accounts = accounts;
        this.views = views;
        this.orgUnits = orgUnits;
        this.jdbc = jdbc;
        this.posting = posting;
        this.idempotency = idempotency;
        this.authorization = authorization;
        this.entries = entries;
        this.audit = audit;
    }

    @Transactional
    public IdempotentResult<JournalEntryView> post(String idempotencyKey, ManualJournalCommand command) {
        authorization.require(AccountingPermission.POST,
                ScopeRef.organization(command.organizationId()));
        return idempotency.execute("accounting.journal.post", scopedKey(idempotencyKey), command,
                201, JournalEntryView.class, () -> {
                    requireOpenToManualPosting(command);
                    return posting.post(command.toJournalCommand());
                });
    }

    /**
     * A control account is not a place to post by hand (core plan 43, X0; study finding 5): a receivable posted without
     * its customer breaks that customer's ledger, and inventory posted without a stock movement breaks the equality of
     * stock value and the general ledger. So the aggregate refuses every line that names a system-only account, except
     * a receivable or payable that names its party - and that only for a holder of {@code ACCOUNTING.CONTROL_ADJUST}.
     * That the named party exists is trusted (accounting may not look into {@code customer} or {@code supplier}); the
     * party contract of plan 43, X3 will check it. Inside the idempotent action: a replayed key returns the stored
     * answer and never re-runs this (proved by {@code ControlAccountPostingIT.replayReturnsTheStoredAnswer}).
     *
     * <p>An account of another organization is skipped here and refused by the posting engine as it always was.
     */
    private void requireOpenToManualPosting(ManualJournalCommand command) {
        if (command.lines() == null) {
            return;
        }
        Map<UUID, LedgerAccount> byId = accounts.findAllById(command.lines().stream()
                        .map(JournalLineCommand::accountId).filter(Objects::nonNull).distinct().toList())
                .stream().collect(Collectors.toMap(LedgerAccount::getId, Function.identity()));
        for (JournalLineCommand line : command.lines()) {
            LedgerAccount account = byId.get(line.accountId());
            if (account == null || !account.getOrganizationId().equals(command.organizationId())) {
                continue;
            }
            if (account.isAdjustableControl()) {
                // The permission first: a caller without it must not learn from a rule message what kind of account an id is.
                authorization.require(AccountingPermission.CONTROL_ADJUST, ScopeRef.organization(command.organizationId()));
            }
            account.requireManuallyPostable(line.customerId(), line.supplierId());
        }
    }

    @Transactional
    public IdempotentResult<JournalEntryView> reverse(String idempotencyKey, UUID entryId,
                                                      Instant occurredAt) {
        requirePostableEntry(entryId);
        return idempotency.execute("accounting.journal.reverse", scopedKey(idempotencyKey),
                Map.of("entryId", entryId.toString(), "occurredAt", occurredAt.toString()),
                201, JournalEntryView.class, () -> posting.reverse(entryId, occurredAt));
    }

    public JournalEntryView getById(UUID id) {
        UUID organizationId = entries.findOrganizationIdById(id)
                .orElseThrow(() -> DomainException.notFound(ENTRY_NOT_FOUND, "journal entry", id));
        if (!authorization.has(AccountingPermission.READ, ScopeRef.organization(organizationId))) {
            recordDenial(id, AccountingPermission.READ.code());
            throw DomainException.notFound(ENTRY_NOT_FOUND, "journal entry", id);
        }
        return views.of(entries.findById(id)
                .orElseThrow(() -> DomainException.notFound(ENTRY_NOT_FOUND, "journal entry", id)));
    }

    /**
     * The organization's journal, newest first by {@code (occurred_at, id)} (core plan 18e-3) —
     * every entry, whichever document posted it, reversals included. Filters combine:
     * {@code sourceDocType} ({@code SALES_INVOICE}, {@code MANUAL}, {@code REVERSAL}…),
     * {@code accountId} (entries with at least one line on that account), {@code locationId} and
     * {@code orgUnitId} (entries with at least one line stamped there; an org unit includes every unit
     * beneath it), and an inclusive time window. Out of scope reads as an empty page, indistinguishable from "none yet" (rule 16).
     */
    @Transactional(readOnly = true)
    public CursorPage<JournalEntryView> list(UUID organizationId, UUID locationId, UUID orgUnitId,
                                             String sourceDocType, UUID accountId, Instant from, Instant to, String cursor, int limit) {
        if (!authorization.has(AccountingPermission.READ, ScopeRef.organization(organizationId))) {
            return CursorPage.empty();
        }
        int size = Cursor.limit(limit);
        List<DocumentKeyset.Condition> conditions = new ArrayList<>(
                DocumentKeyset.filters("source_doc_type", sourceDocType));
        conditions.add(DocumentKeyset.idIn(
                "SELECT journal_entry_id FROM accounting.journal_line WHERE account_id = ?", accountId));
        // Location and org unit are on the lines (core plan 25): an entry matches when any of its lines does.
        conditions.add(DocumentKeyset.idIn(
                "SELECT journal_entry_id FROM accounting.journal_line WHERE location_id = ?", locationId));
        // An org unit means everything under it - the subtree comes from organization's published query, never
        // its tables (rule 4). An unknown unit has an empty subtree, so the filter matches nothing.
        conditions.add(DocumentKeyset.idIn(
                "SELECT journal_entry_id FROM accounting.journal_line WHERE org_unit_id = ANY(?)",
                orgUnitId == null ? null : orgUnits.subtreeIds(orgUnitId).toArray(UUID[]::new)));
        List<DocumentKeyset.Row> rows = DocumentKeyset.page(jdbc, "accounting.journal_entry", organizationId,
                conditions, from, to, DocumentKeyset.after(cursor, LIST_TAG), size);
        List<DocumentKeyset.Row> kept = rows.size() > size ? rows.subList(0, size) : rows;
        Map<UUID, JournalEntry> byId = new HashMap<>();
        entries.findAllWithLinesByIdIn(kept.stream().map(DocumentKeyset.Row::id).toList())
                .forEach(e -> byId.put(e.getId(), e));
        List<JournalEntryView> items = views.of(kept.stream().map(r -> byId.get(r.id())).toList());
        return new CursorPage<>(items, rows.size() > size ? DocumentKeyset.next(LIST_TAG, kept.getLast()) : null);
    }

    private static final String LIST_TAG = "journal-entries";

    /** {@code sourceDocType} values that must NOT be reversed through this generic endpoint,
     *  because doing so leaves state elsewhere out of sync with the ledger. Two different reasons
     *  land a type here:
     *
     *  <ul>
     *  <li>{@code DELIVERY}, {@code GRN} — their own module publishes a dedicated {@code /reverse}
     *      route that unwinds more than the ledger row (stock movements and reservations:
     *      {@code DeliveryService.doReverse}, {@code GoodsReceiptService.reverse}). Reversing the
     *      generic way bypasses that unwind entirely.</li>
     *  <li>{@code SALES_INVOICE}, {@code SUPPLIER_INVOICE}, {@code DIRECT_PURCHASE} — no dedicated
     *      route exists for these, and round 5 read that as "safe to leave reversible here,"
     *      trusting each one's own controller javadoc ("corrected with a manual adjusting journal
     *      entry"). Round 6 proved that wrong, live, for two of the three: reversing a
     *      {@code SalesInvoice} entry zeroes AR while the invoice still reports {@code UNPAID} and
     *      its delivery lines stay permanently marked billed — unbillable and unreversible either
     *      way, and a second order's credit check silently passes because exposure dropped while
     *      billed quantity didn't. Reversing a {@code DirectPurchase} entry zeroes the GL inventory
     *      account while the stock it paid for stays on hand — the stock ledger and general ledger
     *      permanently disagree. {@code SupplierInvoice} is added alongside {@code SalesInvoice} by
     *      the same structural reasoning (its own GRN-line billed-quantity state would go stale
     *      identically) though not separately live-reproduced.</li>
     *  </ul>
     *
     *  <p>{@code STOCK_ADJUSTMENT} and {@code TRANSIT_LOSS} are here for the same reason as {@code DIRECT_PURCHASE}: the
     *  stock they moved would not unwind with the entry. A wrong adjustment is corrected by an opposite adjustment.
     *
     *  <p><strong>This means these three document types currently have no correction mechanism at
     *  all</strong> — not this endpoint, and no module-specific one either. A real fix (a credit
     *  note, or a reversal that also unwinds the document's own state) is deferred, out of scope for
     *  this project's V1 (spec's own deferred-returns/credit-note decision) — tracked in
     *  {@code docs/core/BACKLOG.md}, not silently accepted. */
    private static final Set<String> ENTRY_OWNING_DOCUMENT_TYPES =
            Set.of(SourceDocType.DELIVERY, SourceDocType.GRN, SourceDocType.SALES_INVOICE,
                    SourceDocType.SUPPLIER_INVOICE, SourceDocType.DIRECT_PURCHASE,
                    SourceDocType.STOCK_ADJUSTMENT, SourceDocType.TRANSIT_LOSS, SourceDocType.OPENING_STOCK);

    /**
     * An entry the caller may reverse: in their scope (else 404, rule 16), with
     * {@code ACCOUNTING.POST} (else 403), and not owned by a document type this endpoint is unsafe
     * for (see {@link #ENTRY_OWNING_DOCUMENT_TYPES}'s own javadoc for why each member is there).
     *
     * <p>This check closes a real gap — module-auditor/definition-of-done-auditor, fifth and sixth
     * passes, live: an {@code ACCOUNTING.POST} holder (an ordinary accountant) could reverse a
     * {@code Delivery}'s, {@code SalesInvoice}'s or {@code DirectPurchase}'s own journal entry
     * directly through this endpoint, leaving stock, reservations, billed-quantity state or the
     * stock/GL relationship permanently out of sync with what the ledger now shows. Correcting one
     * of these document types belongs to that document's own module — {@code sales}/{@code
     * purchasing} still call {@link PostingService#reverse} directly for their own documents
     * (unaffected by this check, which only guards the generic HTTP path here); today, for the three
     * invoice/purchase types, that module-specific correction path does not yet exist either (see
     * above). {@code MANUAL}, {@code OPENING_BALANCE}, {@code PAYMENT} and {@code RECEIPT} remain
     * reversible here: a payment/receipt reversal either has no {@code payment_allocation} rows to
     * desync, or is already blocked by {@code ENTRY_HAS_ALLOCATIONS} when it does.
     */
    private void requirePostableEntry(UUID entryId) {
        UUID organizationId = entries.findOrganizationIdById(entryId)
                .orElseThrow(() -> DomainException.notFound(ENTRY_NOT_FOUND, "journal entry", entryId));
        if (!authorization.has(AccountingPermission.READ, ScopeRef.organization(organizationId))) {
            // READ is the check that just failed — record that, not POST (checked next, and only
            // reached if this one passes). Same fix as FiscalCalendarService.requireClosablePeriod.
            recordDenial(entryId, AccountingPermission.READ.code());
            throw DomainException.notFound(ENTRY_NOT_FOUND, "journal entry", entryId);
        }
        authorization.require(AccountingPermission.POST, ScopeRef.organization(organizationId));
        String sourceDocType = entries.findSourceDocTypeById(entryId).orElseThrow(
                () -> new IllegalStateException("journal entry " + entryId + " vanished between checks"));
        if (ENTRY_OWNING_DOCUMENT_TYPES.contains(sourceDocType)) {
            throw new DomainException(ENTRY_OWNED_BY_DOCUMENT,
                    "journal entry " + entryId + " belongs to a " + sourceDocType
                            + " document and cannot be reversed through this endpoint");
        }
    }

    private void recordDenial(UUID entityId, String permission) {
        audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", entityId, Map.of(
                "permission", permission,
                "scopeType", "ORGANIZATION",
                "entityType", "JOURNAL_ENTRY",
                "principal", authorization.current().id().toString()));
    }

    private String scopedKey(String idempotencyKey) {
        return authorization.current().id() + ":" + idempotencyKey;
    }
}
