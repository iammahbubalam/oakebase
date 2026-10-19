package com.oakebase.identity.internal.service;

import com.oakebase.identity.internal.domain.PrivilegeRules;
import com.oakebase.identity.internal.domain.Role;
import com.oakebase.identity.internal.domain.RoleAssignment;
import com.oakebase.identity.internal.error.IdentityError;
import com.oakebase.identity.internal.permission.IdentityPermission;
import com.oakebase.identity.internal.persistence.AccountRepository;
import com.oakebase.identity.internal.persistence.RoleAssignmentRepository;
import com.oakebase.identity.internal.persistence.RoleRepository;
import com.oakebase.identity.internal.service.command.AssignRoleCommand;
import com.oakebase.organization.api.query.LocationQuery;
import com.oakebase.organization.api.query.OrgUnitQuery;
import com.oakebase.organization.api.query.OrganizationQuery;
import com.oakebase.organization.api.view.LocationRef;
import com.oakebase.organization.api.view.OrgUnitRef;
import com.oakebase.organization.api.view.OrganizationView;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.platform.api.security.ScopeType;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/**
 * Granting and revoking roles.
 *
 * <p>Guarded by {@code ROLE_ASSIGN} — <strong>R1</strong>: a location manager may hand out the roles
 * that exist without being able to invent new ones.
 *
 * <p><strong>The permission is checked at the scope being granted</strong>, not globally. Someone
 * holding {@code ROLE_ASSIGN} at one location can staff that location and no other; without that, one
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
    private final LocationQuery locations;
    private final OrgUnitQuery orgUnits;
    private final IdempotencyGuard idempotency;
    private final AccountAccess access;

    RoleAssignmentService(RoleAssignmentRepository assignments, RoleRepository roles,
                          AccountRepository accounts, AuthorizationService authorization,
                          AuditLog audit,
                          OrganizationQuery organizations,
                          LocationQuery locations, OrgUnitQuery orgUnits, IdempotencyGuard idempotency,
                          AccountAccess access) {
        this.access = access;
        this.idempotency = idempotency;
        this.assignments = assignments;
        this.roles = roles;
        this.accounts = accounts;
        this.authorization = authorization;
        this.audit = audit;
        this.organizations = organizations;
        this.locations = locations;
        this.orgUnits = orgUnits;
    }

    /**
     * Grants one role to one account within one scope.
     *
     * <p>All four rules of plan 02 §8 meet here. Read in order: the actor must hold
     * {@code ROLE_ASSIGN} <em>at this scope</em> (R1), must not be granting to themselves (R3), and
     * must be allowed to hand out what the role carries (R2 and R4, in {@code requireMayAssign}).
     */
    /**
     * {@link #assign(AssignRoleCommand)} accepting an optional {@code Idempotency-Key} (core plan 19f,
     * open question 8): a retried grant replays the first response instead of failing as a
     * duplicate. The stored response is whatever {@code toResponse} makes of the described
     * assignment — the controller's view.
     */
    @Transactional
    public <T> IdempotentResult<T> assign(@Nullable String idempotencyKey, AssignRoleCommand command,
                                          Class<T> responseType, Function<DescribedAssignment, T> toResponse) {
        return idempotency.executeOptional("identity.roleAssignment.assign", idempotencyKey,
                authorization.current().id(), command, 201, responseType,
                () -> toResponse.apply(describe(List.of(assign(command))).getFirst()));
    }

    @Transactional
    public RoleAssignment assign(AssignRoleCommand command) {
        // R1, and the scope check: authority over this scope, not over roles in general.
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

        // R6: a super admin is not a valid target for anyone but another super admin - not found, like any unknown id (and on record:
        // handing a role to the owner's account is not an innocent mistake).
        access.requireDiscoverableForChange(command.accountId(), "ROLE_ASSIGN");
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
     *
     * <p><strong>One exception, absolute:</strong> the SUPER_ADMIN role is permanent (owner's rule, 2026-10-20). No caller - not a
     * super admin about another, not a super admin about himself - can withdraw it here
     * ({@code IDENTITY.SUPER_ADMIN_ROLE_PERMANENT}, 409). It is asked <em>after</em> the 404 gates, so a caller who may not even
     * know the account exists is still told it does not.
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

        // R5 (core plan 38). The scope check above says the caller may assign roles *there*; it said nothing about whose roles.
        // The super admin's SUPER_ADMIN is granted at its organization's scope, so an administrator of that organization passed it
        // and could strip the owner - proved on 2026-10-20. Nobody withdraws a role from an account more powerful than themselves;
        // the refusal is audited by mayAdminister (a super admin dominates everyone, so only a lesser caller is ever refused here).
        // Same answer as an unknown id.
        Role withdrawn = roles.findById(assignment.getRoleId()).orElse(null);
        if (!access.mayAdminister(accountId, "ROLE_REVOKE")) {
            throw new DomainException(IdentityError.ASSIGNMENT_NOT_FOUND, "No such role assignment.");
        }
        // Belt and braces for any future platform-wide role that is not SUPER_ADMIN: R4 reserves granting one to a super admin,
        // so withdrawing one is too, even from an account the caller happens to dominate. Recorded like any other refusal.
        if (withdrawn != null && withdrawn.isPlatformWide() && !authorization.current().superAdmin()) {
            access.recordRefusal(accountId, "ROLE_REVOKE");
            throw new DomainException(IdentityError.ASSIGNMENT_NOT_FOUND, "No such role assignment.");
        }
        if (PrincipalLookup.isSuperAdminRole(withdrawn)) {
            // Recorded on purpose: someone tried to strip the owner. The audit writer commits on its own, so the entry survives the
            // rollback this exception causes.
            audit.record("SECURITY.SUPER_ADMIN_REVOKE_REFUSED", "ACCOUNT", accountId,
                    java.util.Map.of("assignmentId", assignmentId.toString(),
                            "actor", authorization.current().id().toString()));
            throw new DomainException(IdentityError.SUPER_ADMIN_ROLE_PERMANENT,
                    "The SUPER_ADMIN role cannot be withdrawn.");
        }
        assignments.delete(assignment);
        audit.record("IDENTITY.ROLE_REVOKED", "ACCOUNT", accountId,
                java.util.Map.of("roleId", assignment.getRoleId().toString(),
                        "scopeType", assignment.scope().type().name(),
                        "scopeId", assignment.scope().id().toString()));
    }

    /**
     * Assignments with the codes and names a screen shows beside them — the role's code and name, the
     * scope's code and name (core plan 19b). One role query and at most one lookup per scope type,
     * however many assignments. A read over rows the caller already obtained through
     * {@link #assign} or {@link #forAccount}, both of which did the authorization.
     */
    @Transactional(readOnly = true)
    public List<DescribedAssignment> describe(List<RoleAssignment> list) {
        Map<UUID, Role> rolesById = new HashMap<>();
        roles.findAllWithPermissions(list.stream().map(RoleAssignment::getRoleId).distinct().toList())
                .forEach(role -> rolesById.put(role.getId(), role));
        Map<UUID, LocationRef> locationNames = locations.refsOf(idsOf(list, ScopeType.LOCATION));
        Map<UUID, OrgUnitRef> orgUnitNames = orgUnits.refsOf(idsOf(list, ScopeType.ORG_UNIT));
        Map<UUID, OrganizationView> organizationNames = new HashMap<>();
        idsOf(list, ScopeType.ORGANIZATION).forEach(id -> organizations.findById(id)
                .ifPresent(organization -> organizationNames.put(id, organization)));
        // Who granted it is shown, except a granter the caller must not learn exists: a super admin's id on an assignment would
        // name it, and asking for that id would then answer 404 where an ordinary account answers 200 (audit of core plan 38).
        Set<UUID> hiddenGranters = access.hiddenAmong(list.stream().map(RoleAssignment::getGrantedBy)
                .filter(java.util.Objects::nonNull).distinct().toList());
        return list.stream().map(assignment -> {
            Role role = rolesById.get(assignment.getRoleId());
            UUID scopeId = assignment.scope().id();
            // Not contains(null): an immutable Set.of() (what a super admin gets) throws on it, and a grant that predates every
            // account has no granter at all.
            UUID granter = assignment.getGrantedBy();
            UUID grantedBy = granter != null && hiddenGranters.contains(granter) ? null : granter;
            return switch (assignment.scope().type()) {
                case ORGANIZATION -> new DescribedAssignment(assignment, role.getCode(), role.getName(),
                        organizationNames.get(scopeId).code(), organizationNames.get(scopeId).name(), grantedBy);
                case LOCATION -> new DescribedAssignment(assignment, role.getCode(), role.getName(),
                        locationNames.get(scopeId).code(), locationNames.get(scopeId).name(), grantedBy);
                case ORG_UNIT -> new DescribedAssignment(assignment, role.getCode(), role.getName(),
                        orgUnitNames.get(scopeId).code(), orgUnitNames.get(scopeId).name(), grantedBy);
            };
        }).toList();
    }

    private static List<UUID> idsOf(List<RoleAssignment> list, ScopeType type) {
        return list.stream().filter(a -> a.scope().type() == type).map(a -> a.scope().id()).distinct().toList();
    }

    /**
     * An assignment with its role's and scope's current code and name, for display, and who granted it as <em>this caller</em>
     * may know it ({@code grantedBy} is null when the granter is hidden from them, or the grant predates every account).
     */
    public record DescribedAssignment(RoleAssignment assignment, Code roleCode, String roleName,
                                      Code scopeCode, String scopeName, @Nullable UUID grantedBy) {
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
        access.requireDiscoverable(accountId);   // R6: a super admin's roles are nobody else's business
        return assignments.findByAccountId(accountId);
    }

    /*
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
            // The system "In transit" location is never a scope: it holds no staff and no grant could
            // mean anything there.
            case LOCATION -> locations.findById(scope.id())
                    .filter(location -> location.status() == LifecycleStatus.ACTIVE && !location.isSystem())
                    .map(location -> location.organizationId());
            case ORG_UNIT -> orgUnits.findById(scope.id())
                    .filter(orgUnit -> orgUnit.status() == LifecycleStatus.ACTIVE)
                    .map(orgUnit -> orgUnit.organizationId());
        };

        return organizationId.orElseThrow(() -> new DomainException(IdentityError.SCOPE_NOT_FOUND,
                "No active " + scope.type().name().toLowerCase(java.util.Locale.ROOT)
                        + " with id " + scope.id() + "."));
    }
}
