package com.oakebase.accounting.internal.service;

import com.oakebase.accounting.api.command.PostingService;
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
     *  because their own module publishes a dedicated {@code /reverse} route that unwinds more than
     *  the ledger row — stock movements and reservations ({@code DeliveryService.doReverse},
     *  {@code GoodsReceiptService.reverse}). Every other source type — {@code MANUAL},
     *  {@code OPENING_BALANCE}, and every append-only document whose own controller javadoc says a
     *  mistake is corrected with "a manual adjusting journal entry" ({@code DirectPurchase},
     *  {@code SupplierInvoice}, {@code SupplierPayment}, {@code SalesInvoice}, {@code
     *  CustomerReceipt}) — has no such route, so this generic endpoint is its documented, intended
     *  correction path, not a bypass. */
    private static final Set<String> ENTRY_OWNING_DOCUMENT_TYPES = Set.of("DELIVERY", "GRN");

    /**
     * An entry the caller may reverse: in their scope (else 404, rule 16), with
     * {@code ACCOUNTING.POST} (else 403), and not owned by a document whose own module publishes a
     * dedicated reversal route.
     *
     * <p>The last check closes a real gap — module-auditor/definition-of-done-auditor, fifth pass,
     * live: an {@code ACCOUNTING.POST} holder (an ordinary accountant, since {@code sales} has no
     * credit-note concept yet) could reverse a {@code Delivery}'s own journal entry directly through
     * this endpoint, bypassing every guard {@code sales} itself enforces on its own {@code /reverse}
     * route — leaving the delivery's stock issue and reservation consumption never unwound even
     * though the ledger showed the reversal. Correcting a {@code DELIVERY} or {@code GRN} document
     * belongs to that document's own module, which knows how to unwind more than just the ledger row
     * — {@code sales}/{@code purchasing} still call {@link PostingService#reverse} directly for their
     * own documents (unaffected by this check, which only guards the generic HTTP path here). Every
     * other document type has no such unwind to miss (confirmed against each one's own controller
     * javadoc, round 5) and is intentionally left reversible here — see round-5 fix-up in
     * {@code PROGRESS.md}: the first cut of this guard wrongly denylisted everything except
     * {@code MANUAL}/{@code OPENING_BALANCE}, breaking {@code DirectPurchase}'s documented reversal
     * path before it shipped.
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
