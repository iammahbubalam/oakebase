package com.oakebase.accounting.internal.service;

import com.oakebase.accounting.api.query.LedgerQuery;
import com.oakebase.accounting.api.view.JournalEntryView;
import com.oakebase.accounting.api.view.TrialBalanceRow;
import com.oakebase.accounting.internal.permission.AccountingPermission;
import com.oakebase.accounting.internal.persistence.LedgerAccountRepository;
import com.oakebase.accounting.internal.web.response.AccountBalanceResponse;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.ScopeRef;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.oakebase.accounting.internal.error.AccountingError.ACCOUNT_NOT_FOUND;

/**
 * The checked HTTP boundary over {@link LedgerQuery} — {@code ACCOUNTING.READ} and organization
 * scope (404-not-403 for out-of-scope, rule 16), the way {@code AccountService} does it. The
 * published {@code LedgerQuery} stays check-free for {@code purchasing}/{@code sales}.
 */
@Service
@Transactional(readOnly = true)
public class LedgerReadService {

    private final LedgerQuery ledger;
    private final LedgerAccountRepository accounts;
    private final AuthorizationService authorization;
    private final AuditLog audit;

    LedgerReadService(LedgerQuery ledger, LedgerAccountRepository accounts,
                      AuthorizationService authorization, AuditLog audit) {
        this.ledger = ledger;
        this.accounts = accounts;
        this.authorization = authorization;
        this.audit = audit;
    }

    public List<TrialBalanceRow> trialBalance(UUID organizationId, UUID fiscalYearId, Instant asOf) {
        authorization.require(AccountingPermission.READ, ScopeRef.organization(organizationId));
        return ledger.trialBalance(organizationId, fiscalYearId, asOf);
    }

    public AccountBalanceResponse accountBalance(UUID accountId, Instant asOf) {
        UUID organizationId = accounts.findOrganizationIdById(accountId)
                .orElseThrow(() -> DomainException.notFound(ACCOUNT_NOT_FOUND, "account", accountId));
        if (!authorization.has(AccountingPermission.READ, ScopeRef.organization(organizationId))) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", accountId, Map.of(
                    "permission", AccountingPermission.READ.code(),
                    "scopeType", "ORGANIZATION",
                    "entityType", "ACCOUNT",
                    "principal", authorization.current().id().toString()));
            throw DomainException.notFound(ACCOUNT_NOT_FOUND, "account", accountId);
        }
        return new AccountBalanceResponse(accountId, asOf, ledger.accountBalance(accountId, asOf));
    }

    /** Traceability for one source document. Results are filtered to the caller's organization. */
    public List<JournalEntryView> entriesForDocument(UUID organizationId, String sourceDocType,
                                                     UUID sourceDocId) {
        authorization.require(AccountingPermission.READ, ScopeRef.organization(organizationId));
        return ledger.entriesForDocument(sourceDocType, sourceDocId).stream()
                .filter(entry -> organizationId.equals(entry.organizationId()))
                .toList();
    }
}
