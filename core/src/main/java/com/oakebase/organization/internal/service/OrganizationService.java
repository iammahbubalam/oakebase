package com.oakebase.organization.internal.service;

import com.oakebase.organization.api.event.OrganizationCreated;
import com.oakebase.organization.api.query.OrganizationQuery;
import com.oakebase.organization.api.view.OrganizationView;
import com.oakebase.organization.internal.domain.Organization;
import com.oakebase.organization.internal.permission.OrganizationPermission;
import com.oakebase.organization.internal.persistence.BranchRepository;
import com.oakebase.organization.internal.persistence.OrganizationRepository;
import com.oakebase.organization.internal.persistence.WarehouseRepository;
import com.oakebase.organization.internal.service.command.CreateOrganizationCommand;
import com.oakebase.organization.internal.service.command.UpdateOrganizationCommand;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.oakebase.organization.internal.error.OrganizationError.ORGANIZATION_CODE_TAKEN;
import static com.oakebase.organization.internal.error.OrganizationError.ORGANIZATION_HAS_ACTIVE_BRANCHES;
import static com.oakebase.organization.internal.error.OrganizationError.ORGANIZATION_HAS_ACTIVE_WAREHOUSES;
import static com.oakebase.organization.internal.error.OrganizationError.ORGANIZATION_NOT_FOUND;

/**
 * The transaction boundary for organizations.
 *
 * <p>Orchestrates; it does not decide. Whether a fiscal month is legal, whether a timezone parses,
 * whether an archived row may be edited — all of that lives in {@link Organization}, tested without
 * a database. What lives here is the part an aggregate cannot know on its own: uniqueness, and
 * whether other aggregates block the operation.
 *
 * <p>One command, one method, one transaction. {@code @Transactional} appears nowhere else in the
 * module, and the boundary test enforces that.
 */
@Service
@Transactional(readOnly = true)
public class OrganizationService implements OrganizationQuery {

    private final AuthorizationService authorization;
    private final AuditLog audit;
    private final OrganizationRepository organizations;
    private final BranchRepository branches;
    private final WarehouseRepository warehouses;
    private final ApplicationEventPublisher events;
    private final IdempotencyGuard idempotency;

    OrganizationService(OrganizationRepository organizations,
                        BranchRepository branches,
                        WarehouseRepository warehouses,
                        AuthorizationService authorization,
                        AuditLog audit,
                        ApplicationEventPublisher events,
                        IdempotencyGuard idempotency) {
        this.events = events;
        this.idempotency = idempotency;
        this.authorization = authorization;
        this.audit = audit;
        this.organizations = organizations;
        this.branches = branches;
        this.warehouses = warehouses;
    }


    /**
     * Checked at the application service, never in the controller.
     *
     * <p>Published {@code api/query} methods deliberately do not check — they are a module-to-module
     * contract, called on behalf of a caller the other module has already authorized.
     *
     * <p><strong>Audits the denial.</strong> {@link AuthorizationService#require} writes
     * {@code SECURITY.PERMISSION_DENIED} on every refusal; this method denies through {@code has()}
     * instead, specifically so an out-of-scope caller gets the same 404 an absent id would (rule
     * 16) rather than the 403 {@code require} throws. That downgrade silently took the audit trail
     * with it — id enumeration across organizations left zero trace, on the module whose entire
     * purpose is scope isolation. Found by the definition-of-done audit, 2026-09-06.
     */
    private void requireRead(UUID organizationId) {
        // 404, not 403 (rule 16).
        if (!authorization.has(OrganizationPermission.READ,
                ScopeRef.organization(organizationId))) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", organizationId,
                    Map.of("permission", OrganizationPermission.READ.code(),
                            "scopeType", "ORGANIZATION",
                            "principal", authorization.current().id().toString()));
            throw new DomainException(ORGANIZATION_NOT_FOUND,
                    "No organization with id " + organizationId + ".");
        }
    }

    private void requireManage(UUID organizationId) {
        requireRead(organizationId);
        authorization.require(OrganizationPermission.MANAGE,
                ScopeRef.organization(organizationId));
    }

    // ---------------------------------------------------------------- commands

    /**
     * {@link #create(CreateOrganizationCommand)} accepting an optional {@code Idempotency-Key} (core
     * plan 19f, open question 8): a retried "create company" replays the first response rather than
     * answering that the code is taken — and never makes a second chart of accounts.
     */
    @Transactional
    public IdempotentResult<OrganizationView> create(@Nullable String idempotencyKey, CreateOrganizationCommand command) {
        return idempotency.executeOptional("organization.organization.create", idempotencyKey,
                authorization.current().id(), command, 201, OrganizationView.class, () -> create(command));
    }

    @Transactional
    public OrganizationView create(CreateOrganizationCommand command) {
        // An organization that does not exist yet sits inside no scope, so there is nothing to
        // check a scoped permission against. In a single-tenant deployment creating one is an
        // owner-level act by definition, so the bypass flag is the check.
        if (!authorization.current().superAdmin()) {
            throw new DomainException(com.oakebase.platform.api.error
                    .CommonError.FORBIDDEN,
                    "Only a super admin may create an organization.");
        }
        requireCodeAvailable(command.code());

        Organization organization = Organization.create(
                command.code(), command.name(), command.legalName(), command.bin(),
                command.baseCurrency(), command.fiscalYearStartMonth(), command.timezone());

        Organization saved = organizations.saveAndFlush(organization);
        // Inside this transaction on purpose: accounting's BEFORE_COMMIT listener builds the chart
        // of accounts, so the company and its chart commit together or not at all (plan 18, C).
        events.publishEvent(new OrganizationCreated(saved.getId()));
        return toView(saved);
    }

    @Transactional
    /*
     * @param expectedVersion the version the caller's {@code If-Match} named. Compared here, inside
     *                        the writing transaction, because a comparison made in an earlier
     *                        read-only transaction cannot see a change committed between the two —
     *                        which is how two concurrent edits both used to succeed.
     */
    public OrganizationView update(UUID id, long expectedVersion, UpdateOrganizationCommand command) {
        requireManage(id);
        Organization organization = require(id);
        organization.requireVersion(expectedVersion);
        organization.update(command.name(), command.legalName(), command.bin(),
                command.fiscalYearStartMonth(), command.timezone());

        // Flush so the returned view carries the incremented @Version. Without it the response —
        // and the ETag built from it — reports the pre-update value, and the client's next
        // If-Match is stale on arrival.
        organizations.flush();
        return toView(organization);
    }

    /**
     * Archiving is blocked while live branches remain. The check spans aggregates, so it cannot
     * live in {@link Organization} — an aggregate may not reach into a repository.
     */
    @Transactional
    public OrganizationView archive(UUID id) {
        requireManage(id);
        Organization organization = require(id);

        if (branches.existsByOrganizationIdAndStatus(id, LifecycleStatus.ACTIVE)) {
            throw DomainException.conflict(ORGANIZATION_HAS_ACTIVE_BRANCHES,
                    "organization " + organization.getCode()
                            + " still has active branches; archive them first");
        }

        // Warehouses hang off the organization directly, so this guard lives here rather than
        // on branch — archiving a company must not strand stock locations.
        if (warehouses.existsByOrganizationIdAndStatus(id, LifecycleStatus.ACTIVE)) {
            throw DomainException.conflict(ORGANIZATION_HAS_ACTIVE_WAREHOUSES,
                    "organization " + organization.getCode()
                            + " still has active warehouses; archive them first");
        }

        organization.archive();
        organizations.flush();
        return toView(organization);
    }

    @Transactional
    public OrganizationView activate(UUID id) {
        requireManage(id);
        Organization organization = require(id);
        organization.activate();
        organizations.flush();
        return toView(organization);
    }

    // ---------------------------------------------------------------- queries

    public List<OrganizationView> findAll() {
        // Filtered, not refused. An administrator scoped to one organization sees that one; a
        // listing that answered 403 would be useless to everyone but a super admin. Filtering also
        // means a list endpoint cannot leak the existence of organizations the caller may not see,
        // which is the same reasoning as answering 404 on a direct read.
        return organizations.findAll().stream()
                .filter(organization -> authorization.has(OrganizationPermission.READ,
                        ScopeRef.organization(organization.getId())))
                .map(OrganizationService::toView)
                .toList();
    }

    @Override
    public Optional<OrganizationView> findById(UUID id) {
        return organizations.findById(id).map(OrganizationService::toView);
    }

    @Override
    public List<UUID> activeOrganizationIds() {
        return organizations.findIdsByStatus(LifecycleStatus.ACTIVE);
    }

    @Override
    public boolean existsAndActive(UUID id) {
        return organizations.existsByIdAndStatus(id, LifecycleStatus.ACTIVE);
    }

    @Override
    public ZoneId timezoneOf(UUID id) {
        return require(id).getTimezone();
    }

    /**
     * The read a controller needs: the view, or a 404. Keeps error codes out of the web layer —
     * a controller that constructs its own {@code NOT_FOUND} is a second place the taxonomy can
     * drift.
     */
    public OrganizationView getById(UUID id) {
        requireRead(id);
        return toView(require(id));
    }

    private Organization require(UUID id) {
        return organizations.findById(id)
                .orElseThrow(() -> DomainException.notFound(
                        ORGANIZATION_NOT_FOUND, "organization", id));
    }

    // ---------------------------------------------------------------- helpers

    private void requireCodeAvailable(Code code) {
        if (organizations.existsByCode(code)) {
            throw DomainException.conflict(ORGANIZATION_CODE_TAKEN,
                    "organization code " + code + " is already in use",
                    Map.of("code", code.value()));
        }
    }

    private static OrganizationView toView(Organization organization) {
        return new OrganizationView(
                organization.getId(),
                organization.getCode(),
                organization.getName(),
                organization.getLegalName(),
                organization.getBin(),
                organization.getBaseCurrency(),
                organization.getFiscalYearStartMonth(),
                organization.getTimezone(),
                organization.getStatus(),
                organization.getVersion());
    }
}
