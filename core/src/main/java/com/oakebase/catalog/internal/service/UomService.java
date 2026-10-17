package com.oakebase.catalog.internal.service;

import com.oakebase.catalog.api.query.UomConverter;
import com.oakebase.catalog.api.query.UomQuery;
import com.oakebase.catalog.api.view.ConvertedLine;
import com.oakebase.catalog.api.view.UomSummary;
import com.oakebase.catalog.api.view.UomView;
import com.oakebase.catalog.internal.domain.Uom;
import com.oakebase.catalog.internal.domain.UomConversion;
import com.oakebase.catalog.internal.permission.CatalogPermission;
import com.oakebase.catalog.internal.persistence.UomConversionRepository;
import com.oakebase.catalog.internal.persistence.UomRepository;
import com.oakebase.catalog.internal.service.command.CreateUomCommand;
import com.oakebase.catalog.internal.service.command.UpdateUomCommand;
import com.oakebase.platform.api.audit.AuditLog;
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

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.oakebase.catalog.internal.error.CatalogError.CONVERSION_NOT_DEFINED;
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
public class UomService implements UomConverter, UomQuery {

    private static final int QUANTITY_SCALE = 6;
    private static final int COST_SCALE = 4;

    private final AuthorizationService authorization;
    private final AuditLog audit;
    private final UomRepository uoms;
    private final UomConversionRepository conversions;

    private final IdempotencyGuard idempotency;

    UomService(UomRepository uoms, UomConversionRepository conversions,
              AuthorizationService authorization, AuditLog audit,
               IdempotencyGuard idempotency) {
        this.idempotency = idempotency;
        this.authorization = authorization;
        this.audit = audit;
        this.uoms = uoms;
        this.conversions = conversions;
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

    /**
     * {@link #create} accepting an optional {@code Idempotency-Key} (core plan 19e): with a key, a
     * retry returns the first call's stored response instead of creating a duplicate or answering
     * that the code is taken; without one, exactly {@link #create}.
     */
    @Transactional
    public IdempotentResult<UomView> create(@Nullable String idempotencyKey, CreateUomCommand command) {
        return idempotency.executeOptional("catalog.uom.create", idempotencyKey, authorization.current().id(),
                command, 201, UomView.class, () -> create(command));
    }

    @Transactional
    public UomView create(CreateUomCommand command) {
        requireManage(command.callerOrganizationId());
        requireCodeAvailable(command.code());

        Uom uom = Uom.create(command.code(), command.name());
        return toView(uoms.save(uom));
    }

    @Transactional
    /*
     * @param expectedVersion the version the caller's {@code If-Match} named, compared inside the
     *                        writing transaction — see {@code LocationService.update}.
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

    /**
     * {@inheritDoc}
     *
     * <p>No authorization check — module-to-module contract, same as every other method here. Not
     * {@code @Transactional} beyond the class-level {@code readOnly = true}: a pure read, no write.
     */
    @Override
    public ConvertedLine convert(UUID productId, BigDecimal quantity, BigDecimal unitCost,
                                 UUID fromUomId, UUID toUomId) {
        if (fromUomId.equals(toUomId)) {
            return new ConvertedLine(quantity, unitCost);
        }
        Resolved resolved = resolve(productId, fromUomId, toUomId);
        return new ConvertedLine(resolved.quantity(quantity), resolved.unitCost(unitCost));
    }

    @Override
    public Map<BigDecimal, BigDecimal> convertAll(UUID productId, Collection<BigDecimal> quantities,
                                                  UUID fromUomId, UUID toUomId) {
        if (quantities.isEmpty()) {
            return Map.of();
        }
        if (fromUomId.equals(toUomId)) {
            return quantities.stream().distinct().collect(Collectors.toMap(quantity -> quantity, quantity -> quantity));
        }
        Resolved resolved = resolve(productId, fromUomId, toUomId);
        return quantities.stream().distinct().collect(Collectors.toMap(quantity -> quantity, resolved::quantity));
    }

    /**
     * The one place a conversion is looked up: the stored direction first, then the inverse row with the factor inverted -
     * only one direction needs to be seeded per pair, rather than requiring both rows for every conversion anyone will ever
     * ask for. A conversion is a factor and which way it applies; both {@code convert} and {@code convertAll} apply it
     * through the same two methods, so they cannot round differently.
     */
    private Resolved resolve(UUID productId, UUID fromUomId, UUID toUomId) {
        Optional<UomConversion> direct = conversions
                .findByProductIdAndFromUomIdAndToUomId(productId, fromUomId, toUomId);
        if (direct.isPresent()) {
            return new Resolved(direct.get().getFactor(), false);
        }
        Optional<UomConversion> inverse = conversions
                .findByProductIdAndFromUomIdAndToUomId(productId, toUomId, fromUomId);
        if (inverse.isPresent()) {
            return new Resolved(inverse.get().getFactor(), true);
        }
        throw new DomainException(CONVERSION_NOT_DEFINED,
                "no conversion exists for product " + productId + " between " + fromUomId
                        + " and " + toUomId);
    }

    private record Resolved(BigDecimal factor, boolean inverted) {

        BigDecimal quantity(BigDecimal quantity) {
            return inverted
                    ? quantity.divide(factor, QUANTITY_SCALE, RoundingMode.HALF_UP)
                    : quantity.multiply(factor).setScale(QUANTITY_SCALE, RoundingMode.HALF_UP);
        }

        BigDecimal unitCost(BigDecimal unitCost) {
            return inverted
                    ? unitCost.multiply(factor).setScale(COST_SCALE, RoundingMode.HALF_UP)
                    : unitCost.divide(factor, COST_SCALE, RoundingMode.HALF_UP);
        }
    }

    public UomView getById(UUID id) {
        requireGlobalRead();
        return toView(require(id));
    }

    public CursorPage<UomView> list(String cursor, int limit) {
        requireGlobalRead();
        int size = Cursor.limit(limit);
        List<String> after = Cursor.decode(cursor, "uoms", 2);
        List<Uom> fetched = after == null
                ? uoms.firstPage(Limit.of(size + 1))
                : uoms.pageAfter(Cursor.key(after.get(0), Code::of), Cursor.uuid(after.get(1)),
                        Limit.of(size + 1));
        return CursorPage.of(fetched, size, UomService::toView,
                last -> Cursor.encode("uoms", last.getCode(), last.getId()));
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

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, UomSummary> summariesOf(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return uoms.summariesByIdIn(Set.copyOf(ids)).stream()
                .collect(Collectors.toMap(UomSummary::id, summary -> summary));
    }
}
