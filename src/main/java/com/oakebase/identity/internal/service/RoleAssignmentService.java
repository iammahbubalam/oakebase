package com.oakebase.identity.internal.service;

import com.oakebase.identity.internal.domain.Role;
import com.oakebase.identity.internal.domain.RoleAssignment;
import com.oakebase.identity.internal.error.IdentityError;
import com.oakebase.identity.internal.permission.IdentityPermission;
import com.oakebase.identity.internal.persistence.AccountRepository;
import com.oakebase.identity.internal.persistence.RoleAssignmentRepository;
import com.oakebase.identity.internal.persistence.RoleRepository;
import com.oakebase.identity.internal.service.command.AssignRoleCommand;
import com.oakebase.organization.api.query.BranchQuery;
import com.oakebase.organization.api.query.OrganizationQuery;
import com.oakebase.organization.api.query.WarehouseQuery;
import com.oakebase.identity.internal.domain.PrivilegeRules;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.shared.LifecycleStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Granting and revoking roles.
 *
 * <p>Guarded by {@code ROLE_ASSIGN} — <strong>R1</strong>: a branch manager may hand out the roles
 * that exist without being able to invent new ones.
 *
 * <p><strong>The permission is checked at the scope being granted</strong>, not globally. Someone
 * holding {@code ROLE_ASSIGN} at one branch can staff that branch and no other; without that, one
 * permission would let any administrator place people anywhere in the business.
 */
@Service
public class RoleAssignmentService {

    private final RoleAssignmentRepository assignments;
    private final RoleRepository roles;
    private final AccountRepository accounts;
    private final AuthorizationService authorization;
    private final AuditLog audit;

    private final OrganizationQuery organizations;
    private final BranchQuery branches;
    private final WarehouseQuery warehouses;

    RoleAssignmentService(RoleAssignmentRepository assignments, RoleRepository roles,
                          AccountRepository accounts, AuthorizationService authorization,
                          AuditLog audit,
                          OrganizationQuery organizations,
                          BranchQuery branches, WarehouseQuery warehouses) {
        this.assignments = assignments;
        this.roles = roles;
        this.accounts = accounts;
        this.authorization = authorization;
        this.audit = audit;
        this.organizations = organizations;
        this.branches = branches;
        this.warehouses = warehouses;
    }

    /**
     * Grants one role to one account within one scope.
     *
     * <p>All four rules of plan 02 §8 meet here. Read in order: the actor must hold
     * {@code ROLE_ASSIGN} <em>at this scope</em> (R1), must not be granting to themselves (R3), and
     * must be allowed to hand out what the role carries (R2 and R4, in {@code requireMayAssign}).
     */
    @Transactional
    public RoleAssignment assign(AssignRoleCommand command) {
        // R1, and the scope check: authority over this branch, not over roles in general.
        authorization.require(IdentityPermission.ROLE_ASSIGN, command.scope());
        CurrentUser actor = authorization.current();

        // R3 — before anything else, so a self-assignment is refused without the actor learning
        // whether the role or the scope they named was valid.
        PrivilegeRules.requireNotSelf(actor, command.accountId());

        // Which organization this grant lands in. Resolved before the account is checked, because
        // it is what the account has to belong to.
        UUID targetOrganization = owningOrganization(command.scope());

        // An account from another organization must not become reachable inside this one. Without
        // this the scope check proved only that the *caller* may grant here; the account id was
        // taken on trust, so an administrator could hand an outsider a role in their own
        // organization. Same error code as a nonexistent id — rule 16.
        if (!accounts.existsByIdAndOrganizationId(command.accountId(), targetOrganization)) {
            throw new DomainException(IdentityError.ACCOUNT_NOT_FOUND,
                    "No account with id " + command.accountId() + ".");
        }

        Role role = roles.findById(command.roleId()).orElseThrow(() ->
                new DomainException(IdentityError.ROLE_NOT_FOUND,
                        "No role with id " + command.roleId() + "."));

        if (role.getStatus() != LifecycleStatus.ACTIVE) {
            // An archived role grants nothing at resolution time, so assigning one would create a
            // row that looks like access and confers none.
            throw new DomainException(IdentityError.ROLE_NOT_FOUND,
                    "Role " + role.getCode() + " is archived and cannot be assigned.");
        }

        // A role belongs to the organization it was created in (plan 04) and may be assigned only
        // there or below — the same "GCP custom role, defining scope bounds usage" shape the
        // account and scope checks above already follow. A platform-wide role (SUPER_ADMIN today)
        // has no organization to match and is allowed through here; requireMayAssign below is what
        // actually gates who may hand one out. Same error code as a role that does not exist at
        // all — rule 16, and the reason RoleAssignmentService never reveals that a role from
        // another organization exists.
        if (!role.isPlatformWide() && !role.belongsTo(targetOrganization)) {
            throw new DomainException(IdentityError.ROLE_NOT_FOUND,
                    "No role with id " + command.roleId() + ".");
        }

        // R2 and R4.
        PrivilegeRules.requireMayAssign(authorization, actor, role, command.scope());

        if (assignments.existsByAccountIdAndRoleIdAndScopeTypeAndScopeId(
                command.accountId(), command.roleId(), command.scope().type(),
                command.scope().id())) {
            throw new DomainException(IdentityError.ASSIGNMENT_EXISTS,
                    "This account already holds this role in this scope.");
        }

        RoleAssignment granted = assignments.save(RoleAssignment.grant(
                command.accountId(), command.roleId(), command.scope(), actor.id()));

        // Who gave whom what, and where. This is the entry that makes the one thing the four
        // escalation rules cannot prevent — two administrators granting each other — detectable.
        audit.record("IDENTITY.ROLE_ASSIGNED", "ACCOUNT", command.accountId(),
                java.util.Map.of("roleId", command.roleId().toString(),
                        "roleCode", role.getCode().value(),
                        "scopeType", command.scope().type().name(),
                        "scopeId", command.scope().id().toString()));
        return granted;
    }

    /**
     * Withdraws one grant.
     *
     * <p>Revoking from oneself is permitted, unlike granting: giving up authority is not
     * escalation, and refusing it would leave an administrator unable to reduce their own access.
     */
    @Transactional
    public void revoke(UUID accountId, UUID assignmentId) {
        RoleAssignment assignment = assignments.findById(assignmentId)
                .filter(candidate -> candidate.getAccountId().equals(accountId))
                .orElseThrow(() -> new DomainException(IdentityError.ASSIGNMENT_NOT_FOUND,
                        "No such role assignment."));

        // The scope of the grant being removed, not a global permission: the same authority that
        // would have been needed to create it.
        // Deliberately not authorization.require(...): that answers 403 COMMON.FORBIDDEN, while an
        // id that does not exist answers 404 IDENTITY.ASSIGNMENT_NOT_FOUND. Differing in both
        // status and code makes this endpoint an oracle — DELETE against a guessed id says whether
        // the grant is real. Rule 16 wants one answer for "not yours" and "not there".
        if (!authorization.has(IdentityPermission.ROLE_ASSIGN, assignment.scope())) {
            throw new DomainException(IdentityError.ASSIGNMENT_NOT_FOUND,
                    "No such role assignment.");
        }

        assignments.delete(assignment);
        audit.record("IDENTITY.ROLE_REVOKED", "ACCOUNT", accountId,
                java.util.Map.of("roleId", assignment.getRoleId().toString(),
                        "scopeType", assignment.scope().type().name(),
                        "scopeId", assignment.scope().id().toString()));
    }

    /**
     * Every role this account holds, provided the account is inside the organization named.
     *
     * <p>The organization check is not decoration. Without it the permission proved only that the
     * caller may read users <em>in their own organization</em>, and the account id was then taken
     * on trust — so an administrator could enumerate another organization's grants, which is a map
     * of who to attack there.
     */
    @Transactional(readOnly = true)
    public List<RoleAssignment> forAccount(UUID accountId, UUID organizationId) {
        authorization.require(IdentityPermission.USER_READ, ScopeRef.organization(organizationId));

        if (!accounts.existsByIdAndOrganizationId(accountId, organizationId)) {
            // Same code as an id that never existed. Rule 16.
            throw new DomainException(IdentityError.ACCOUNT_NOT_FOUND,
                    "No account with id " + accountId + ".");
        }
        return assignments.findByAccountId(accountId);
    }

    /**
     * A grant over a scope that does not exist would sit in the table matching nothing — access
     * that looks granted and is not. Cross-module, so there is no foreign key to catch it (spec
     * §7.1); this check is what stands in for one.
     */
    /**
     * The organization a scope sits in, proving on the way that the scope exists and is active.
     *
     * <p>Replaces a plain existence check. Existence was never the whole question: a grant has to
     * land somewhere, and knowing <em>where</em> is what lets the account being granted be checked
     * against it. Asked through {@code organization}'s published {@code api/query}, never its
     * tables.
     *
     * @throws DomainException {@code IDENTITY.SCOPE_NOT_FOUND} if the scope is unknown or archived
     */
    private UUID owningOrganization(ScopeRef scope) {
        Optional<UUID> organizationId = switch (scope.type()) {
            case ORGANIZATION -> organizations.existsAndActive(scope.id())
                    ? Optional.of(scope.id())
                    : Optional.empty();
            case BRANCH -> branches.findById(scope.id())
                    .filter(branch -> branch.status() == LifecycleStatus.ACTIVE)
                    .map(branch -> branch.organizationId());
            case WAREHOUSE -> warehouses.findById(scope.id())
                    .filter(warehouse -> warehouse.status() == LifecycleStatus.ACTIVE)
                    .map(warehouse -> warehouse.organizationId());
        };

        return organizationId.orElseThrow(() -> new DomainException(IdentityError.SCOPE_NOT_FOUND,
                "No active " + scope.type().name().toLowerCase(java.util.Locale.ROOT)
                        + " with id " + scope.id() + "."));
    }
}
