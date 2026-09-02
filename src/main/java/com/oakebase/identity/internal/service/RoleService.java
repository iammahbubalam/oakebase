package com.oakebase.identity.internal.service;

import com.oakebase.identity.internal.domain.Role;
import com.oakebase.identity.internal.error.IdentityError;
import com.oakebase.identity.internal.permission.IdentityPermission;
import com.oakebase.identity.internal.persistence.RoleAssignmentRepository;
import com.oakebase.identity.internal.persistence.RoleRepository;
import com.oakebase.identity.internal.service.command.SaveRoleCommand;
import com.oakebase.identity.internal.domain.PrivilegeRules;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Creating and editing roles.
 *
 * <p>Guarded by {@code ROLE_MANAGE}, which is <strong>R1</strong>: managing roles and assigning
 * them are separate permissions. A branch manager gets {@code ROLE_ASSIGN} and never
 * {@code ROLE_MANAGE}, so they can hand out the roles that exist and cannot invent new ones.
 *
 * <p>Roles are global — a role is a named set of permissions, and where it applies is decided when
 * it is assigned. The permission to manage them is therefore checked at organization scope: a role
 * created here can be assigned anywhere, so the authority to create one is organization-wide by
 * nature and pretending otherwise would be a scope check that means nothing.
 */
@Service
public class RoleService {

    private final RoleRepository roles;
    private final RoleAssignmentRepository assignments;
    private final PermissionSyncService permissions;
    private final AuthorizationService authorization;
    private final AuditLog audit;

    RoleService(RoleRepository roles, RoleAssignmentRepository assignments,
                PermissionSyncService permissions, AuthorizationService authorization,
                AuditLog audit) {
        this.roles = roles;
        this.assignments = assignments;
        this.permissions = permissions;
        this.authorization = authorization;
        this.audit = audit;
    }

    @Transactional
    public UUID create(UUID organizationId, SaveRoleCommand command) {
        CurrentUser actor = requireRoleManagement(organizationId);
        Set<String> requested = validatePermissions(command.permissionCodes());

        PrivilegeRules.requireMayGrantIdentityPermissions(actor, requested);
        PrivilegeRules.requireWithinActorPermissions(actor, requested);

        Code code = Code.of(command.code());
        if (roles.existsByCode(code)) {
            throw new DomainException(IdentityError.ROLE_CODE_TAKEN,
                    "Another role already uses the code " + code + ".");
        }

        UUID id = roles.save(Role.create(code, command.name(), command.description(), requested))
                .getId();
        audit.record("IDENTITY.ROLE_CREATED", "ROLE", id,
                Map.of("code", code.value(), "permissions", String.join(",", requested)));
        return id;
    }

    /**
     * Replaces the role's name, description and permission set.
     *
     * <p>The subset rule is applied to the <em>resulting</em> set, not to what changed. Checking
     * only the added permissions would let an actor edit a role they could not have created, and a
     * role that already exceeds their authority is not one they may extend by any amount.
     */
    @Transactional
    /**
     * @param expectedVersion the version the caller's {@code If-Match} named. Compared here, inside
     *                        the writing transaction, because a comparison made in an earlier
     *                        read-only transaction cannot see a change committed between the two —
     *                        which is how two concurrent edits both used to succeed.
     */
    public void update(UUID organizationId, UUID roleId, long expectedVersion,
                       SaveRoleCommand command) {
        CurrentUser actor = requireRoleManagement(organizationId);
        Role role = require(roleId);
        role.requireVersion(expectedVersion);

        Set<String> requested = validatePermissions(command.permissionCodes());

        // Checked against the existing role too: an actor who may not grant what the role already
        // carries may not edit it at all, or they could strip a permission, edit freely, and add
        // it back through a second role.
        PrivilegeRules.requireWithinActorPermissions(actor, role.getPermissionCodes());
        PrivilegeRules.requireMayGrantIdentityPermissions(actor, requested);
        PrivilegeRules.requireWithinActorPermissions(actor, requested);

        // Throws ROLE_IS_SYSTEM for a seeded role — see Role.requireEditable.
        Set<String> before = role.getPermissionCodes();
        role.update(command.name(), command.description(), requested);
        // Both sets, because "who widened this role" is the question an audit is read to answer.
        audit.record("IDENTITY.ROLE_UPDATED", "ROLE", roleId,
                Map.of("code", role.getCode().value(),
                        "before", String.join(",", before),
                        "after", String.join(",", requested)));
    }

    @Transactional
    public void archive(UUID organizationId, UUID roleId) {
        CurrentUser actor = requireRoleManagement(organizationId);
        Role role = require(roleId);

        PrivilegeRules.requireWithinActorPermissions(actor, role.getPermissionCodes());

        if (assignments.existsByRoleId(roleId)) {
            // Archiving underneath live assignments would silently strip permissions from whoever
            // holds it, with nothing to say so. Revoking first makes the loss deliberate.
            throw new DomainException(IdentityError.ROLE_IN_USE,
                    "The role is still assigned. Revoke those assignments first.");
        }

        role.archive();
    }

    @Transactional(readOnly = true)
    public List<Role> listActive(UUID organizationId) {
        authorization.require(IdentityPermission.ROLE_READ, ScopeRef.organization(organizationId));
        // ...WithPermissions, not the derived query: the permission collection is eager,
        // so the plain finder costs one extra select per role. See RoleRepository.
        return roles.findByStatusWithPermissions(LifecycleStatus.ACTIVE);
    }

    @Transactional(readOnly = true)
    public Role get(UUID organizationId, UUID roleId) {
        authorization.require(IdentityPermission.ROLE_READ, ScopeRef.organization(organizationId));
        return require(roleId);
    }

    // ---------------------------------------------------------------- helpers

    /** R1: {@code ROLE_MANAGE}, never {@code ROLE_ASSIGN}. */
    private CurrentUser requireRoleManagement(UUID organizationId) {
        authorization.require(IdentityPermission.ROLE_MANAGE, ScopeRef.organization(organizationId));
        return authorization.current();
    }

    private Role require(UUID roleId) {
        return roles.findById(roleId).orElseThrow(() ->
                new DomainException(IdentityError.ROLE_NOT_FOUND, "No role with id " + roleId + "."));
    }

    /**
     * Every requested code must be one a module actually declares and still declares.
     *
     * <p>An undeclared code is not harmless: it would sit in {@code role_permission} matching
     * nothing, so the role would appear to grant something and grant nothing — a permission that
     * silently does not work is worse than one that is refused. A stale code is rejected for the
     * same reason.
     */
    private Set<String> validatePermissions(Set<String> requested) {
        if (requested == null || requested.isEmpty()) {
            throw new DomainException(IdentityError.ROLE_EMPTY,
                    "A role must grant at least one permission.");
        }
        Set<String> live = permissions.liveCodes();
        List<String> unknown = requested.stream().filter(code -> !live.contains(code)).sorted().toList();
        if (!unknown.isEmpty()) {
            throw new DomainException(IdentityError.PERMISSION_UNKNOWN,
                    "Not a declared permission: " + String.join(", ", unknown));
        }
        return requested;
    }
}
