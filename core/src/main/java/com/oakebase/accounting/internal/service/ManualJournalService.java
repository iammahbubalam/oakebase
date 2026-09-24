package com.oakebase.accounting.internal.service;

import com.oakebase.accounting.api.command.PostingService;
import com.oakebase.accounting.api.type.SourceDocType;
import com.oakebase.accounting.api.view.JournalEntryView;
import com.oakebase.accounting.internal.permission.AccountingPermission;
import com.oakebase.accounting.internal.persistence.JournalEntryRepository;
import com.oakebase.accounting.internal.service.command.ManualJournalCommand;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.ScopeRef;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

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

    ManualJournalService(PostingService posting, IdempotencyGuard idempotency,
                         AuthorizationService authorization, JournalEntryRepository entries,
                         AuditLog audit) {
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
                201, JournalEntryView.class, () -> posting.post(command.toJournalCommand()));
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
        return PostingServiceImpl.toView(entries.findById(id)
                .orElseThrow(() -> DomainException.notFound(ENTRY_NOT_FOUND, "journal entry", id)));
    }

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
     *  <p><strong>This means these three document types currently have no correction mechanism at
     *  all</strong> — not this endpoint, and no module-specific one either. A real fix (a credit
     *  note, or a reversal that also unwinds the document's own state) is deferred, out of scope for
     *  this project's V1 (spec's own deferred-returns/credit-note decision) — tracked in
     *  {@code docs/core/BACKLOG.md}, not silently accepted. */
    private static final Set<String> ENTRY_OWNING_DOCUMENT_TYPES =
            Set.of(SourceDocType.DELIVERY, SourceDocType.GRN, SourceDocType.SALES_INVOICE,
                    SourceDocType.SUPPLIER_INVOICE, SourceDocType.DIRECT_PURCHASE);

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
