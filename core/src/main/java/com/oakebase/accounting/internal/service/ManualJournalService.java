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
import java.util.UUID;

import static com.oakebase.accounting.internal.error.AccountingError.ENTRY_NOT_FOUND;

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

    /**
     * An entry the caller may reverse: in their scope (else 404, rule 16) and with
     * {@code ACCOUNTING.POST} (else 403).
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
