package com.oakebase.organization.internal.service;

import com.oakebase.organization.api.query.BranchQuery;
import com.oakebase.organization.api.view.BranchSummary;
import com.oakebase.organization.api.view.BranchView;
import com.oakebase.organization.internal.domain.Branch;
import com.oakebase.organization.internal.permission.OrganizationPermission;
import com.oakebase.organization.internal.persistence.BranchRepository;
import com.oakebase.organization.internal.persistence.OrganizationRepository;
import com.oakebase.organization.internal.service.command.CreateBranchCommand;
import com.oakebase.organization.internal.service.command.UpdateBranchCommand;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.oakebase.organization.internal.error.OrganizationError.BRANCH_CODE_TAKEN;
import static com.oakebase.organization.internal.error.OrganizationError.BRANCH_NOT_FOUND;
import static com.oakebase.organization.internal.error.OrganizationError.BRANCH_ORGANIZATION_INACTIVE;

/**
 * The transaction boundary for branches.
 *
 * <p>Two things live here that {@link Branch} cannot enforce alone, because each needs a
 * repository: the owning organization exists and is active, and the code is free within that
 * organization. There is no warehouse guard on archive — see {@link #archive}: warehouses belong
 * to the organization, not to a branch, so archiving one strands nothing.
 */
@Service
@Transactional(readOnly = true)
public class BranchService implements BranchQuery {

    private final AuthorizationService authorization;
    private final AuditLog audit;
    private final BranchRepository branches;
    private final OrganizationRepository organizations;

    private final IdempotencyGuard idempotency;

    BranchService(BranchRepository branches, OrganizationRepository organizations,
                  AuthorizationService authorization, AuditLog audit,
                  IdempotencyGuard idempotency) {
        this.idempotency = idempotency;
        this.branches = branches;
        this.organizations = organizations;
        this.authorization = authorization;
        this.audit = audit;
    }

    /**
     * The checks below are at the <strong>application service</strong>, never in the controller.
     * Scheduled jobs, event handlers and import routines never pass through a filter chain, and a
     * check that lives only in the web layer silently exempts every one of them.
     *
     * <p>Methods published through {@code api/query} — {@code findById}, {@code existsAndActive},
     * {@code findByOrganization} — deliberately do <em>not</em> check. They are a module-to-module
     * contract, called on behalf of a caller the other module has already authorized; requiring a
     * permission there would mean {@code identity} needed branch permissions to validate a scope.
     *
     * <p><strong>Audits the denial.</strong> {@link AuthorizationService#require} writes
     * {@code SECURITY.PERMISSION_DENIED} on every refusal; this method denies through {@code has()}
     * instead, specifically so an out-of-scope caller gets the same 404 an absent id would (rule
     * 16) rather than the 403 {@code require} throws. That downgrade silently took the audit trail
     * with it — cross-branch id enumeration, the exact attack this module exists to catch, left
     * zero trace. Found by the definition-of-done audit, 2026-09-06.
     */
    private void requireRead(UUID branchId) {
        // 404, not 403. A 403 confirms the branch exists, which is exactly the cross-branch
        // information leak this rule exists to prevent (rule 16).
        if (!authorization.has(OrganizationPermission.BRANCH_READ, ScopeRef.branch(branchId))) {
            audit.record("SECURITY.PERMISSION_DENIED", "SCOPE", branchId,
                    Map.of("permission", OrganizationPermission.BRANCH_READ.code(),
                            "scopeType", "BRANCH",
                            "principal", authorization.current().id().toString()));
            throw new DomainException(BRANCH_NOT_FOUND,
                    "No branch with id " + branchId + ".");
        }
    }

    private void requireManage(UUID branchId) {
        // Read first: someone who may not even see this branch must be told it does not exist,
        // rather than that they may not change it.
        requireRead(branchId);
        authorization.require(OrganizationPermission.BRANCH_MANAGE, ScopeRef.branch(branchId));
    }

    // ---------------------------------------------------------------- commands

    /**
     * {@link #create} accepting an optional {@code Idempotency-Key} (core plan 19e): with a key, a
     * retry returns the first call's stored response instead of creating a duplicate or answering
     * that the code is taken; without one, exactly {@link #create}.
     */
    @Transactional
    public IdempotentResult<BranchView> create(@Nullable String idempotencyKey, CreateBranchCommand command) {
        return idempotency.executeOptional("organization.branch.create", idempotencyKey, authorization.current().id(),
                command, 201, BranchView.class, () -> create(command));
    }

    @Transactional
    public BranchView create(CreateBranchCommand command) {
        // Checked at the organization: a branch that does not exist yet has no scope of its own.
        authorization.require(OrganizationPermission.BRANCH_MANAGE,
                ScopeRef.organization(command.organizationId()));
        requireActiveOrganization(command.organizationId());
        requireCodeAvailable(command.organizationId(), command.code());

        Branch branch = Branch.create(command.organizationId(), command.code(), command.name(),
                command.address(), command.phone(), command.email());

        return toView(branches.save(branch));
    }

    @Transactional
    /*
     * @param expectedVersion the version the caller's {@code If-Match} named. Compared here, inside
     *                        the writing transaction, because a comparison made in an earlier
     *                        read-only transaction cannot see a change committed between the two —
     *                        which is how two concurrent edits both used to succeed.
     */
    public BranchView update(UUID id, long expectedVersion, UpdateBranchCommand command) {
        requireManage(id);
        Branch branch = require(id);
        branch.requireVersion(expectedVersion);
        branch.update(command.name(), command.address(), command.phone(), command.email());
        branches.flush();
        return toView(branch);
    }

    /**
     * No warehouse guard: warehouses belong to the organization, not to this branch, so archiving
     * a branch strands nothing.
     */
    @Transactional
    public BranchView archive(UUID id) {
        requireManage(id);
        Branch branch = require(id);
        branch.archive();
        branches.flush();
        return toView(branch);
    }

    /**
     * Reactivating under an archived organization is refused. Otherwise a branch could become
     * live inside a company that is not, and every downstream scope check would silently accept it.
     */
    @Transactional
    public BranchView activate(UUID id) {
        requireManage(id);
        Branch branch = require(id);
        requireActiveOrganization(branch.getOrganizationId());
        branch.activate();
        branches.flush();
        return toView(branch);
    }

    // ---------------------------------------------------------------- queries

    @Override
    public Optional<BranchView> findById(UUID id) {
        return branches.findById(id).map(BranchService::toView);
    }

    @Override
    public boolean existsAndActive(UUID id) {
        return branches.existsByIdAndStatus(id, LifecycleStatus.ACTIVE);
    }

    /**
     * The controller's list, filtered to what the caller can actually see. Separate from the
     * published {@link #findByOrganization} on purpose: that one is a module-to-module contract
     * with no caller of its own to authorize, and merging the two would make {@code identity} need
     * branch permissions to validate a scope.
     *
     * <p>Was a blanket {@code authorization.require(BRANCH_READ, organization scope)} — which
     * demanded org-wide read and refused everyone else outright, so a user holding {@code
     * BRANCH_READ} only at their own branch got a 403 trying to list the one branch they actually
     * have. Filtering per row instead is what {@link
     * com.oakebase.organization.internal.service.OrganizationService#findAll}
     * already does for organizations; scope inheritance in {@code AuthorizationService.has} means
     * an organization-wide grant still sees everything, so nothing above loses reach.
     *
     * <p><strong>That first fix introduced an N+1.</strong> Calling {@code authorization.has(...,
     * ScopeRef.branch(id))} per row makes {@code AuthorizationServiceImpl} re-derive each branch's
     * owning organization with a database read, every time the exact scope does not match — which
     * it never does for the common case, an admin holding the grant at the organization. Measured:
     * ten branches, eleven queries. But every row here already belongs to {@code organizationId} —
     * {@link #findByOrganization} guarantees it — so there is nothing to derive. Checking the
     * organization-wide grant once, up front, answers the common case in one query; only a caller
     * without that grant falls through to a per-row check, and that check asks for an exact match
     * with no ancestors to resolve, so it costs nothing further — {@code CurrentUser.holds} reads
     * the grant set already loaded for the request, not the database.
     */
    @Transactional(readOnly = true)
    public List<BranchView> listFor(UUID organizationId) {
        List<BranchView> all = findByOrganization(organizationId);

        if (authorization.has(OrganizationPermission.BRANCH_READ, ScopeRef.organization(organizationId))) {
            return all;
        }

        CurrentUser caller = authorization.current();
        return all.stream()
                .filter(branch -> caller.holds(OrganizationPermission.BRANCH_READ,
                        ScopeRef.branch(branch.id()), Set.of()))
                .toList();
    }

    @Override
    public List<BranchView> findByOrganization(UUID organizationId) {
        return branches.findByOrganizationIdOrderByCodeAsc(organizationId).stream()
                .map(BranchService::toView)
                .toList();
    }

    /**
     * The read a controller needs: the view, or a 404. Keeps error codes out of the web layer —
     * a controller that constructs its own {@code NOT_FOUND} is a second place the taxonomy can
     * drift.
     */
    public BranchView getById(UUID id) {
        requireRead(id);
        return toView(require(id));
    }

    private Branch require(UUID id) {
        return branches.findById(id)
                .orElseThrow(() -> DomainException.notFound(BRANCH_NOT_FOUND, "branch", id));
    }

    // ---------------------------------------------------------------- helpers

    private void requireActiveOrganization(UUID organizationId) {
        if (!organizations.existsByIdAndStatus(organizationId, LifecycleStatus.ACTIVE)) {
            // Deliberately one code for "missing" and "archived". Distinguishing them tells a
            // caller that an organization it cannot use nonetheless exists.
            throw DomainException.conflict(BRANCH_ORGANIZATION_INACTIVE,
                    "organization " + organizationId + " does not exist or is archived",
                    Map.of("organizationId", organizationId.toString()));
        }
    }

    private void requireCodeAvailable(UUID organizationId, Code code) {
        if (branches.existsByOrganizationIdAndCode(organizationId, code)) {
            throw DomainException.conflict(BRANCH_CODE_TAKEN,
                    "branch code " + code + " is already used in this organization",
                    Map.of("code", code.value()));
        }
    }

    private static BranchView toView(Branch branch) {
        return new BranchView(
                branch.getId(),
                branch.getOrganizationId(),
                branch.getCode(),
                branch.getName(),
                branch.getAddress(),
                branch.getPhone(),
                branch.getEmail(),
                branch.getStatus(),
                branch.getVersion());
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, BranchSummary> summariesOf(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return branches.summariesByIdIn(Set.copyOf(ids)).stream()
                .collect(Collectors.toMap(BranchSummary::id, summary -> summary));
    }
}
