package com.oakebase.accounting.internal.service;

import com.oakebase.accounting.api.view.PaymentTermLineView;
import com.oakebase.accounting.api.view.PaymentTermView;
import com.oakebase.accounting.internal.domain.PaymentTerm;
import com.oakebase.accounting.internal.permission.AccountingPermission;
import com.oakebase.accounting.internal.persistence.PaymentTermRepository;
import com.oakebase.accounting.internal.service.command.CreatePaymentTermCommand;
import com.oakebase.organization.api.query.OrganizationQuery;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.platform.api.web.Cursor;
import com.oakebase.platform.api.web.CursorPage;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.oakebase.accounting.internal.error.AccountingError.ACCOUNT_ORGANIZATION_INACTIVE;
import static com.oakebase.accounting.internal.error.AccountingError.PAYMENT_TERM_CODE_TAKEN;
import static com.oakebase.accounting.internal.error.AccountingError.PAYMENT_TERM_NOT_FOUND;

/**
 * The transaction boundary for payment terms (core plan 43, X3e): how an invoice or a bill falls due. Org-scoped master data,
 * the shape of {@code PostingRuleService} - read to see (otherwise 404, rule 16), manage to change, an audit entry for every
 * change. Managing takes {@code ACCOUNTING.MANAGE_ACCOUNTS}. No edit: a term's lines are fixed at creation, so a different
 * schedule is a different term; the one thing that changes is that it is archived.
 */
@Service
@Transactional(readOnly = true)
public class PaymentTermService {

    private static final String CURSOR_TAG = "payment-terms";

    private final AuthorizationService authorization;
    private final AuditLog audit;
    private final PaymentTermRepository terms;
    private final OrganizationQuery organizations;
    private final IdempotencyGuard idempotency;

    PaymentTermService(AuthorizationService authorization, AuditLog audit, PaymentTermRepository terms,
                       OrganizationQuery organizations, IdempotencyGuard idempotency) {
        this.authorization = authorization;
        this.audit = audit;
        this.terms = terms;
        this.organizations = organizations;
        this.idempotency = idempotency;
    }

    // ---------------------------------------------------------------- commands

    /** {@link #create} accepting an optional {@code Idempotency-Key}: a retry returns the first call's stored response. */
    @Transactional
    public IdempotentResult<PaymentTermView> create(@Nullable String idempotencyKey, CreatePaymentTermCommand command) {
        return idempotency.executeOptional("accounting.paymentTerm.create", idempotencyKey, authorization.current().id(),
                command, 201, PaymentTermView.class, () -> create(command));
    }

    @Transactional
    public PaymentTermView create(CreatePaymentTermCommand command) {
        UUID organizationId = command.organizationId();
        authorization.require(AccountingPermission.MANAGE_ACCOUNTS, ScopeRef.organization(organizationId));
        if (!organizations.existsAndActive(organizationId)) {
            throw DomainException.conflict(ACCOUNT_ORGANIZATION_INACTIVE,
                    "organization " + organizationId + " does not exist or is archived",
                    Map.of("organizationId", organizationId.toString()));
        }
        PaymentTerm term = PaymentTerm.create(organizationId, command.code(), command.name(), command.lines());
        if (terms.existsByOrganizationIdAndCode(organizationId, command.code())) {
            throw codeTaken(command.code());
        }
        try {
            terms.saveAndFlush(term);
        } catch (DataIntegrityViolationException e) {
            String message = e.getMostSpecificCause().getMessage();
            if (message != null && message.contains("payment_term_code_unique")) {
                throw codeTaken(command.code());
            }
            throw e;
        }
        audit.record("ACCOUNTING.PAYMENT_TERM_CREATED", "PAYMENT_TERM", term.getId(), detail(term));
        return toView(term);
    }

    @Transactional
    public PaymentTermView archive(UUID id) {
        PaymentTerm term = requireManageable(id);
        term.archive();
        terms.flush();
        audit.record("ACCOUNTING.PAYMENT_TERM_ARCHIVED", "PAYMENT_TERM", term.getId(), detail(term));
        return toView(term);
    }

    // ---------------------------------------------------------------- queries

    public PaymentTermView getById(UUID id) {
        return toView(requireReadable(id));
    }

    /** All-or-nothing by organization scope, like the other lists of this module: nothing readable reads as an empty page. */
    @Transactional(readOnly = true)
    public CursorPage<PaymentTermView> listFor(UUID organizationId, @Nullable LifecycleStatus status, @Nullable String cursor,
                                               int limit) {
        if (!authorization.has(AccountingPermission.READ, ScopeRef.organization(organizationId))) {
            return CursorPage.empty();
        }
        int size = Cursor.limit(limit);
        List<String> after = Cursor.decode(cursor, CURSOR_TAG, 1);
        List<PaymentTerm> fetched = terms.page(organizationId, status, after == null ? null : Cursor.uuid(after.get(0)),
                Limit.of(size + 1));
        return CursorPage.of(fetched, size, PaymentTermService::toView, last -> Cursor.encode(CURSOR_TAG, last.getId()));
    }

    // ---------------------------------------------------------------- helpers

    private PaymentTerm requireReadable(UUID id) {
        UUID organizationId = terms.findOrganizationIdById(id)
                .orElseThrow(() -> DomainException.notFound(PAYMENT_TERM_NOT_FOUND, "payment term", id));
        if (!authorization.has(AccountingPermission.READ, ScopeRef.organization(organizationId))) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", id, Map.of(
                    "permission", AccountingPermission.READ.code(),
                    "scopeType", "ORGANIZATION",
                    "principal", authorization.current().id().toString()));
            throw DomainException.notFound(PAYMENT_TERM_NOT_FOUND, "payment term", id);
        }
        return terms.findById(id).orElseThrow(() -> DomainException.notFound(PAYMENT_TERM_NOT_FOUND, "payment term", id));
    }

    /** Readable (else the same 404), then manageable (else 403). */
    private PaymentTerm requireManageable(UUID id) {
        PaymentTerm term = requireReadable(id);
        authorization.require(AccountingPermission.MANAGE_ACCOUNTS, ScopeRef.organization(term.getOrganizationId()));
        return term;
    }

    private static DomainException codeTaken(Code code) {
        return DomainException.conflict(PAYMENT_TERM_CODE_TAKEN,
                "payment term code " + code + " is already used in this organization", Map.of("code", code.value()));
    }

    private static Map<String, Object> detail(PaymentTerm term) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("organizationId", term.getOrganizationId().toString());
        detail.put("code", term.getCode().value());
        detail.put("name", term.getName());
        detail.put("status", term.getStatus().name());
        detail.put("lines", term.getLines().stream()
                .map(line -> line.percent().stripTrailingZeros().toPlainString() + "% after " + line.days() + " days").toList());
        return detail;
    }

    static PaymentTermView toView(PaymentTerm term) {
        return new PaymentTermView(term.getId(), term.getOrganizationId(), term.getCode(), term.getName(), term.getStatus(),
                term.getVersion(),
                term.getLines().stream().map(line -> new PaymentTermLineView(line.percent(), line.days())).toList());
    }
}
