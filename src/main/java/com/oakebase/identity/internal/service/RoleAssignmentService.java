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
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.shared.LifecycleStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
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
    private final PrivilegeRules rules;
    private final AuditLog audit;

    private final OrganizationQuery organizations;
    private final BranchQuery branches;
    private final WarehouseQuery warehouses;

    RoleAssignmentService(RoleAssignmentRepository assignments, RoleRepository roles,
                          AccountRepository accounts, AuthorizationService authorization,
                          PrivilegeRules rules, AuditLog audit,
                          OrganizationQuery organizations,
                          BranchQuery branches, WarehouseQuery warehouses) {
        this.assignments = assignments;
        this.roles = roles;
        this.accounts = accounts;
        this.authorization = authorization;
        this.rules = rules;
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
        rules.requireNotSelf(actor, command.accountId());

        if (!accounts.existsById(command.accountId())) {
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

        // R2 and R4.
        rules.requireMayAssign(actor, role);

        requireScopeExists(command.scope());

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
        authorization.require(IdentityPermission.ROLE_ASSIGN, assignment.scope());

        assignments.delete(assignment);
        audit.record("IDENTITY.ROLE_REVOKED", "ACCOUNT", accountId,
                java.util.Map.of("roleId", assignment.getRoleId().toString(),
                        "scopeType", assignment.scope().type().name(),
                        "scopeId", assignment.scope().id().toString()));
    }

    @Transactional(readOnly = true)
    public List<RoleAssignment> forAccount(UUID accountId, UUID organizationId) {
        authorization.require(IdentityPermission.USER_READ, ScopeRef.organization(organizationId));
        return assignments.findByAccountId(accountId);
    }

    /**
     * A grant over a scope that does not exist would sit in the table matching nothing — access
     * that looks granted and is not. Cross-module, so there is no foreign key to catch it (spec
     * §7.1); this check is what stands in for one.
     */
    private void requireScopeExists(ScopeRef scope) {
        boolean exists = switch (scope.type()) {
            case ORGANIZATION -> organizations.existsAndActive(scope.id());
            case BRANCH -> branches.existsAndActive(scope.id());
            case WAREHOUSE -> warehouses.existsAndActive(scope.id());
        };
        if (!exists) {
            throw new DomainException(IdentityError.SCOPE_NOT_FOUND,
                    "No active " + scope.type().name().toLowerCase(java.util.Locale.ROOT)
                            + " with id " + scope.id() + ".");
        }
    }
}
