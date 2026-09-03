package com.oakebase.catalog.internal.service;

import com.oakebase.catalog.api.query.UomConverter;
import com.oakebase.catalog.api.view.UomView;
import com.oakebase.catalog.internal.domain.Uom;
import com.oakebase.catalog.internal.permission.CatalogPermission;
import com.oakebase.catalog.internal.persistence.UomRepository;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.catalog.internal.service.command.CreateUomCommand;
import com.oakebase.catalog.internal.service.command.UpdateUomCommand;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.oakebase.catalog.internal.error.CatalogError.UOM_CODE_TAKEN;
import static com.oakebase.catalog.internal.error.CatalogError.UOM_NOT_FOUND;

/**
 * The transaction boundary for units of measure.
 *
 * <p>Global data with no scope of its own — see {@link Uom}. Reads are checked by
 * {@link #requireGlobalRead()}, not {@link AuthorizationService#require}, because there is no
 * single {@code ScopeRef} that means "everywhere": the caller must hold {@code UOM_READ} in some
 * organization, any organization, which is exactly what {@code require(permission, scope)} cannot
 * express with one scope argument. Writes go through the ordinary path, checked at the caller's
 * own organization (plan 05, "Permissions").
 */
@Service
@Transactional(readOnly = true)
public class UomService implements UomConverter {

    private final AuthorizationService authorization;
    private final AuditLog audit;
    private final UomRepository uoms;

    UomService(UomRepository uoms, AuthorizationService authorization, AuditLog audit) {
        this.authorization = authorization;
        this.audit = audit;
        this.uoms = uoms;
    }

    /**
     * Denials here bypass {@link AuthorizationService#require}, so they must record the same
     * {@code SECURITY.PERMISSION_DENIED} entry it writes on every other refusal — otherwise this
     * one path leaves no trace, and a caller probing {@code GET /api/v1/uoms} without the grant
     * would do so invisibly.
     */
    private void requireGlobalRead() {
        CurrentUser caller = authorization.current();
        if (caller.superAdmin()) {
            return;
        }
        boolean held = caller.grants().stream()
                .anyMatch(grant -> grant.isFor(CatalogPermission.UOM_READ));
        if (!held) {
            audit.record("SECURITY.PERMISSION_DENIED", Map.of(
                    "permission", CatalogPermission.UOM_READ.code(),
                    "scopeType", "ANY",
                    "principal", caller.id().toString()));
            throw new DomainException(com.oakebase.platform.api.error.CommonError
                    .FORBIDDEN, "You do not hold this permission in this scope.");
        }
    }

    private void requireManage(UUID callerOrganizationId) {
        authorization.require(CatalogPermission.UOM_MANAGE, ScopeRef.organization(callerOrganizationId));
    }

    // ---------------------------------------------------------------- commands

    @Transactional
    public UomView create(CreateUomCommand command) {
        requireManage(command.callerOrganizationId());
        requireCodeAvailable(command.code());

        Uom uom = Uom.create(command.code(), command.name());
        return toView(uoms.save(uom));
    }

    @Transactional
    /**
     * @param expectedVersion the version the caller's {@code If-Match} named, compared inside the
     *                        writing transaction — see {@code WarehouseService.update}.
     */
    public UomView update(UUID id, long expectedVersion, UpdateUomCommand command) {
        requireManage(command.callerOrganizationId());
        Uom uom = require(id);
        uom.requireVersion(expectedVersion);
        uom.update(command.name());
        uoms.flush();
        return toView(uom);
    }

    // ---------------------------------------------------------------- queries

    @Override
    public Optional<UomView> findById(UUID id) {
        return uoms.findById(id).map(UomService::toView);
    }

    @Override
    public boolean existsAndActive(UUID id) {
        return uoms.existsByIdAndStatus(id, LifecycleStatus.ACTIVE);
    }

    @Override
    public List<UomView> findAll() {
        return uoms.findAllByOrderByCodeAsc().stream().map(UomService::toView).toList();
    }

    public UomView getById(UUID id) {
        requireGlobalRead();
        return toView(require(id));
    }

    public List<UomView> list() {
        requireGlobalRead();
        return findAll();
    }

    private Uom require(UUID id) {
        return uoms.findById(id)
                .orElseThrow(() -> DomainException.notFound(UOM_NOT_FOUND, "unit of measure", id));
    }

    // ---------------------------------------------------------------- helpers

    private void requireCodeAvailable(Code code) {
        if (uoms.existsByCode(code)) {
            throw DomainException.conflict(UOM_CODE_TAKEN,
                    "unit of measure code " + code + " is already in use",
                    Map.of("code", code.value()));
        }
    }

    private static UomView toView(Uom uom) {
        return new UomView(uom.getId(), uom.getCode(), uom.getName(), uom.getStatus(), uom.getVersion());
    }
}
