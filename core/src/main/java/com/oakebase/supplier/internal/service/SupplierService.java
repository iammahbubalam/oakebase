package com.oakebase.supplier.internal.service;

import com.oakebase.organization.api.query.OrganizationQuery;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.platform.api.web.Cursor;
import com.oakebase.platform.api.web.CursorPage;
import com.oakebase.platform.api.web.SearchText;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import com.oakebase.shared.Text;
import com.oakebase.supplier.api.query.SupplierQuery;
import com.oakebase.supplier.api.view.SupplierSummary;
import com.oakebase.supplier.api.view.SupplierView;
import com.oakebase.supplier.internal.domain.Supplier;
import com.oakebase.supplier.internal.permission.SupplierPermission;
import com.oakebase.supplier.internal.persistence.SupplierRepository;
import com.oakebase.supplier.internal.service.command.CreateSupplierCommand;
import com.oakebase.supplier.internal.service.command.UpdateSupplierCommand;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.oakebase.supplier.internal.error.SupplierError.BIN_TAKEN;
import static com.oakebase.supplier.internal.error.SupplierError.CODE_TAKEN;
import static com.oakebase.supplier.internal.error.SupplierError.NOT_FOUND;
import static com.oakebase.supplier.internal.error.SupplierError.ORGANIZATION_INACTIVE;

/**
 * The transaction boundary for suppliers. Same shape as {@code CategoryService} — organization-
 * scoped master data, no children whose absence gates archive.
 */
@Service
@Transactional(readOnly = true)
public class SupplierService implements SupplierQuery {

    private final AuthorizationService authorization;
    private final AuditLog audit;
    private final SupplierRepository suppliers;
    private final OrganizationQuery organizations;

    private final IdempotencyGuard idempotency;

    SupplierService(SupplierRepository suppliers, OrganizationQuery organizations,
                    AuthorizationService authorization, AuditLog audit,
                    IdempotencyGuard idempotency) {
        this.idempotency = idempotency;
        this.authorization = authorization;
        this.audit = audit;
        this.suppliers = suppliers;
        this.organizations = organizations;
    }

    /**
     * Loads and authorizes in one step. There is no {@code SUPPLIER} {@code ScopeType} — a supplier
     * is authorized at its owning organization's scope, and the only way to learn that scope is to
     * read the row. If the row is absent <em>or</em> the caller lacks {@code SUPPLIER.READ} at its
     * organization, this throws the same {@code NOT_FOUND} either way (rule 16) — a 403 here would
     * confirm the supplier exists.
     *
     * <p>Package-private, not {@code private}: {@code SupplierAddressService} and
     * {@code SupplierContactService} reuse this exact check rather than re-deriving it — both hang
     * a sub-resource off a supplier and need the identical "does this supplier exist, and may this
     * caller read it" question answered the same way, including the same {@code NOT_FOUND} shape.
     *
     * <p><strong>Audits the denial.</strong> {@link AuthorizationService#require} writes
     * {@code SECURITY.PERMISSION_DENIED} on every refusal; this method denies through {@code has()}
     * instead, specifically so an out-of-scope caller gets the same 404 an absent id would (rule
     * 16) rather than the 403 {@code require} throws. That downgrade silently took the audit trail
     * with it — cross-organization id enumeration, the exact attack this check exists to catch,
     * left zero trace. Same defect class {@code WarehouseService.requireRead} already found and
     * fixed, 2026-09-06; found again here by the definition-of-done audit, 2026-09-08.
     */
    Supplier requireReadable(UUID supplierId) {
        Supplier supplier = suppliers.findById(supplierId)
                .orElseThrow(() -> DomainException.notFound(NOT_FOUND, "supplier", supplierId));
        if (!authorization.has(SupplierPermission.READ,
                ScopeRef.organization(supplier.getOrganizationId()))) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", supplierId,
                    Map.of("permission", SupplierPermission.READ.code(),
                            "scopeType", "ORGANIZATION",
                            "principal", authorization.current().id().toString()));
            throw DomainException.notFound(NOT_FOUND, "supplier", supplierId);
        }
        return supplier;
    }

    /** Package-private for the same reason as {@link #requireReadable} — see there. */
    Supplier requireManageable(UUID supplierId) {
        Supplier supplier = requireReadable(supplierId);
        authorization.require(SupplierPermission.MANAGE,
                ScopeRef.organization(supplier.getOrganizationId()));
        return supplier;
    }

    // ---------------------------------------------------------------- commands

    /**
     * {@link #create} accepting an optional {@code Idempotency-Key} (core plan 19e): with a key, a
     * retry returns the first call's stored response instead of creating a duplicate or answering
     * that the code is taken; without one, exactly {@link #create}.
     */
    @Transactional
    public IdempotentResult<SupplierView> create(@Nullable String idempotencyKey, CreateSupplierCommand command) {
        return idempotency.executeOptional("supplier.supplier.create", idempotencyKey, authorization.current().id(),
                command, 201, SupplierView.class, () -> create(command));
    }

    @Transactional
    public SupplierView create(CreateSupplierCommand command) {
        authorization.require(SupplierPermission.MANAGE,
                ScopeRef.organization(command.organizationId()));
        requireActiveOrganization(command.organizationId());
        requireCodeAvailable(command.organizationId(), command.code());
        // Normalised once, here, and used for both the availability check and the aggregate call
        // below — checking the raw value would let leading/trailing whitespace slip past this
        // check and still collide with an existing row once Supplier.apply trims it, surfacing as
        // a generic constraint-violation 409 instead of SUPPLIER.BIN_TAKEN. Found by the
        // definition-of-done audit, 2026-09-08.
        String bin = Text.trimToNull(command.bin());
        requireBinAvailable(command.organizationId(), bin);

        Supplier supplier = Supplier.create(command.organizationId(), command.code(),
                command.name(), command.legalName(), command.supplierKind(),
                command.nationalId(), bin, command.tin(), command.tradeLicenseNo(),
                command.category(), command.paymentTermsDays(), command.leadTimeDays(),
                command.preferred(), command.preferredPaymentMethod(), command.bankName(),
                command.bankBranch(), command.bankAccountNumber(), command.bankRoutingNumber(),
                command.mobileBankingProvider(), command.mobileBankingNumber(),
                command.website(), command.notes());

        return toView(suppliers.save(supplier));
    }

    /**
     * @param expectedVersion the version the caller's {@code If-Match} named, compared inside the
     *                        writing transaction — see {@code WarehouseService.update}.
     */
    @Transactional
    public SupplierView update(UUID id, long expectedVersion, UpdateSupplierCommand command) {
        Supplier supplier = requireManageable(id);
        supplier.requireVersion(expectedVersion);

        // Normalised before the comparison and the check, same reasoning as create() above —
        // otherwise a re-sent BIN differing only in whitespace looks like a change and gets
        // needlessly re-validated, or worse, passes a whitespace-corrupted check.
        String bin = Text.trimToNull(command.bin());
        // Only re-validated when it is actually changing — same reasoning as
        // ProductService.update's barcode check: the request is a full replace, so an unchanged
        // bin is echoed back on every ordinary edit.
        if (!Objects.equals(bin, supplier.getBin())) {
            requireBinAvailable(supplier.getOrganizationId(), bin);
        }

        supplier.update(command.name(), command.legalName(), command.supplierKind(),
                command.nationalId(), bin, command.tin(), command.tradeLicenseNo(),
                command.category(), command.paymentTermsDays(), command.leadTimeDays(),
                command.preferred(), command.preferredPaymentMethod(), command.bankName(),
                command.bankBranch(), command.bankAccountNumber(), command.bankRoutingNumber(),
                command.mobileBankingProvider(), command.mobileBankingNumber(),
                command.website(), command.notes());

        suppliers.flush();
        return toView(supplier);
    }

    @Transactional
    public SupplierView archive(UUID id) {
        Supplier supplier = requireManageable(id);
        supplier.archive();
        suppliers.flush();
        return toView(supplier);
    }

    @Transactional
    public SupplierView activate(UUID id) {
        Supplier supplier = requireManageable(id);
        requireActiveOrganization(supplier.getOrganizationId());
        supplier.activate();
        suppliers.flush();
        return toView(supplier);
    }

    // ---------------------------------------------------------------- queries

    /** Same reasoning as {@code CategoryService.listFor}: all-or-nothing, one shared scope. */
    @Transactional(readOnly = true)
    public CursorPage<SupplierView> listFor(UUID organizationId, String q, String cursor, int limit) {
        if (!authorization.has(SupplierPermission.READ, ScopeRef.organization(organizationId))) {
            return CursorPage.empty();
        }
        int size = Cursor.limit(limit);
        List<String> after = Cursor.decode(cursor, "suppliers", 2);
        String search = SearchText.normalize(q);
        List<Supplier> fetched = search != null
                ? suppliers.search(organizationId, SearchText.prefix(search), SearchText.contains(search),
                        after == null ? null : Cursor.key(after.get(0), Code::of).value(),
                        after == null ? null : Cursor.uuid(after.get(1)), size + 1)
                : suppliers.page(organizationId,
                        after == null ? null : Cursor.key(after.get(0), Code::of),
                        after == null ? null : Cursor.uuid(after.get(1)), Limit.of(size + 1));
        return CursorPage.of(fetched, size, SupplierService::toView,
                last -> Cursor.encode("suppliers", last.getCode(), last.getId()));
    }

    public SupplierView getById(UUID id) {
        return toView(requireReadable(id));
    }

    @Override
    public Optional<SupplierView> findById(UUID id) {
        return suppliers.findById(id).map(SupplierService::toView);
    }

    @Override
    public boolean existsAndActive(UUID id) {
        return suppliers.existsByIdAndStatus(id, LifecycleStatus.ACTIVE);
    }

    @Override
    public Optional<UUID> organizationOf(UUID supplierId) {
        return suppliers.findOrganizationIdById(supplierId);
    }

    // ---------------------------------------------------------------- helpers

    private void requireActiveOrganization(UUID organizationId) {
        if (!organizations.existsAndActive(organizationId)) {
            throw DomainException.conflict(ORGANIZATION_INACTIVE,
                    "organization " + organizationId + " does not exist or is archived",
                    Map.of("organizationId", organizationId.toString()));
        }
    }

    private void requireCodeAvailable(UUID organizationId, Code code) {
        if (suppliers.existsByOrganizationIdAndCode(organizationId, code)) {
            throw DomainException.conflict(CODE_TAKEN,
                    "supplier code " + code + " is already used in this organization",
                    Map.of("code", code.value()));
        }
    }

    /**
     * Called on create (where no row can collide with itself) and on update only when the BIN is
     * actually changing (see the caller) — so "taken" here always means taken by a different row.
     */
    private void requireBinAvailable(UUID organizationId, String bin) {
        if (bin == null) {
            return;
        }
        if (suppliers.existsByOrganizationIdAndBin(organizationId, bin)) {
            throw DomainException.conflict(BIN_TAKEN,
                    "BIN " + bin + " is already used in this organization",
                    Map.of("bin", bin));
        }
    }

    private static SupplierView toView(Supplier supplier) {
        return new SupplierView(
                supplier.getId(),
                supplier.getOrganizationId(),
                supplier.getCode(),
                supplier.getName(),
                supplier.getLegalName(),
                supplier.getSupplierKind(),
                supplier.getNationalId(),
                supplier.getBin(),
                supplier.getTin(),
                supplier.getTradeLicenseNo(),
                supplier.getCategory(),
                supplier.getPaymentTermsDays(),
                supplier.getLeadTimeDays(),
                supplier.isPreferred(),
                supplier.getPreferredPaymentMethod(),
                supplier.getBankName(),
                supplier.getBankBranch(),
                supplier.getBankAccountNumber(),
                supplier.getBankRoutingNumber(),
                supplier.getMobileBankingProvider(),
                supplier.getMobileBankingNumber(),
                supplier.getWebsite(),
                supplier.getNotes(),
                supplier.getStatus(),
                supplier.getVersion());
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, SupplierSummary> summariesOf(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return suppliers.summariesByIdIn(Set.copyOf(ids)).stream()
                .collect(Collectors.toMap(SupplierSummary::id, summary -> summary));
    }
}
