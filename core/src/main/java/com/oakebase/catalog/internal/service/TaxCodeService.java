package com.oakebase.catalog.internal.service;

import com.oakebase.catalog.api.query.TaxCodeQuery;
import com.oakebase.catalog.api.view.TaxCodeView;
import com.oakebase.catalog.internal.domain.TaxCode;
import com.oakebase.catalog.internal.permission.CatalogPermission;
import com.oakebase.catalog.internal.persistence.TaxCodeRepository;
import com.oakebase.catalog.internal.service.command.CreateTaxCodeCommand;
import com.oakebase.catalog.internal.service.command.UpdateTaxCodeCommand;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.platform.api.web.Cursor;
import com.oakebase.platform.api.web.CursorPage;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.oakebase.catalog.internal.error.CatalogError.TAX_CODE_NOT_FOUND;
import static com.oakebase.catalog.internal.error.CatalogError.TAX_CODE_TAKEN;

/**
 * The transaction boundary for tax codes. Same shape as {@link UomService} — global data, no
 * scope of its own; see there for why reads and writes are checked differently.
 */
@Service
@Transactional(readOnly = true)
public class TaxCodeService implements TaxCodeQuery {

    private final AuthorizationService authorization;
    private final AuditLog audit;
    private final TaxCodeRepository taxCodes;

    private final IdempotencyGuard idempotency;

    TaxCodeService(TaxCodeRepository taxCodes, AuthorizationService authorization, AuditLog audit,
                   IdempotencyGuard idempotency) {
        this.idempotency = idempotency;
        this.authorization = authorization;
        this.audit = audit;
        this.taxCodes = taxCodes;
    }

    /**
     * Denials here bypass {@link AuthorizationService#require}, so they must record the same
     * {@code SECURITY.PERMISSION_DENIED} entry it writes on every other refusal — see
     * {@code UomService.requireGlobalRead}.
     */
    private void requireGlobalRead() {
        CurrentUser caller = authorization.current();
        if (caller.superAdmin()) {
            return;
        }
        boolean held = caller.grants().stream()
                .anyMatch(grant -> grant.isFor(CatalogPermission.TAX_CODE_READ));
        if (!held) {
            audit.record("SECURITY.PERMISSION_DENIED", Map.of(
                    "permission", CatalogPermission.TAX_CODE_READ.code(),
                    "scopeType", "ANY",
                    "principal", caller.id().toString()));
            throw new DomainException(CommonError.FORBIDDEN,
                    "You do not hold this permission in this scope.");
        }
    }

    private void requireManage(UUID callerOrganizationId) {
        authorization.require(CatalogPermission.TAX_CODE_MANAGE,
                ScopeRef.organization(callerOrganizationId));
    }

    // ---------------------------------------------------------------- commands

    /**
     * {@link #create} accepting an optional {@code Idempotency-Key} (core plan 19e): with a key, a
     * retry returns the first call's stored response instead of creating a duplicate or answering
     * that the code is taken; without one, exactly {@link #create}.
     */
    @Transactional
    public IdempotentResult<TaxCodeView> create(@Nullable String idempotencyKey, CreateTaxCodeCommand command) {
        return idempotency.executeOptional("catalog.taxCode.create", idempotencyKey, authorization.current().id(),
                command, 201, TaxCodeView.class, () -> create(command));
    }

    @Transactional
    public TaxCodeView create(CreateTaxCodeCommand command) {
        requireManage(command.callerOrganizationId());
        requireCodeAvailable(command.code());

        TaxCode taxCode = TaxCode.create(command.code(), command.name(), command.rate(),
                command.priceInclusive(), command.inputAccountId(), command.outputAccountId());

        return toView(taxCodes.save(taxCode));
    }

    @Transactional
    /*
     * @param expectedVersion the version the caller's {@code If-Match} named, compared inside the
     *                        writing transaction — see {@code WarehouseService.update}.
     */
    public TaxCodeView update(UUID id, long expectedVersion, UpdateTaxCodeCommand command) {
        requireManage(command.callerOrganizationId());
        TaxCode taxCode = require(id);
        taxCode.requireVersion(expectedVersion);
        taxCode.update(command.name(), command.rate(), command.priceInclusive(),
                command.inputAccountId(), command.outputAccountId());
        taxCodes.flush();
        return toView(taxCode);
    }

    // ---------------------------------------------------------------- queries

    @Override
    public Optional<TaxCodeView> findById(UUID id) {
        return taxCodes.findById(id).map(TaxCodeService::toView);
    }

    @Override
    public boolean existsAndActive(UUID id) {
        return taxCodes.existsByIdAndStatus(id, LifecycleStatus.ACTIVE);
    }

    @Override
    public List<TaxCodeView> findAll() {
        return taxCodes.findAllByOrderByCodeAsc().stream().map(TaxCodeService::toView).toList();
    }

    public TaxCodeView getById(UUID id) {
        requireGlobalRead();
        return toView(require(id));
    }

    public CursorPage<TaxCodeView> list(String cursor, int limit) {
        requireGlobalRead();
        int size = Cursor.limit(limit);
        List<String> after = Cursor.decode(cursor, "tax-codes", 2);
        List<TaxCode> fetched = after == null
                ? taxCodes.firstPage(Limit.of(size + 1))
                : taxCodes.pageAfter(Cursor.key(after.get(0), Code::of), Cursor.uuid(after.get(1)),
                        Limit.of(size + 1));
        return CursorPage.of(fetched, size, TaxCodeService::toView,
                last -> Cursor.encode("tax-codes", last.getCode(), last.getId()));
    }

    private TaxCode require(UUID id) {
        return taxCodes.findById(id)
                .orElseThrow(() -> DomainException.notFound(TAX_CODE_NOT_FOUND, "tax code", id));
    }

    // ---------------------------------------------------------------- helpers

    private void requireCodeAvailable(Code code) {
        if (taxCodes.existsByCode(code)) {
            throw DomainException.conflict(TAX_CODE_TAKEN,
                    "tax code " + code + " is already in use",
                    Map.of("code", code.value()));
        }
    }

    private static TaxCodeView toView(TaxCode taxCode) {
        return new TaxCodeView(
                taxCode.getId(),
                taxCode.getCode(),
                taxCode.getName(),
                taxCode.getRate(),
                taxCode.isPriceInclusive(),
                taxCode.getInputAccountId(),
                taxCode.getOutputAccountId(),
                taxCode.getStatus(),
                taxCode.getVersion());
    }
}
