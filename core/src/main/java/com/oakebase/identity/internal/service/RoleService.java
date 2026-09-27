package com.oakebase.identity.internal.service;

import com.oakebase.identity.internal.domain.PrivilegeRules;
import com.oakebase.identity.internal.domain.Role;
import com.oakebase.identity.internal.error.IdentityError;
import com.oakebase.identity.internal.permission.IdentityPermission;
import com.oakebase.identity.internal.persistence.RoleAssignmentRepository;
import com.oakebase.identity.internal.persistence.RoleRepository;
import com.oakebase.identity.internal.service.command.SaveRoleCommand;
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

import java.util.HashMap;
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
 * <p>A role belongs to the organization it was created in — plan 04. {@code organizationId} here
 * does double duty, the same way it already does in {@code UserService}: it is both the scope the
 * {@code ROLE_MANAGE} check runs against and the organization the role is stamped with, so a role
 * built inside one organization can never be assigned inside another. The one exception is
 * {@code SUPER_ADMIN}, seeded with no organization at all — see {@code Role.isPlatformWide}.
 */
@Service
public class RoleService {

    private final RoleRepository roles;
    private final RoleAssignmentRepository assignments;
    private final PermissionSyncService permissions;
    private final AuthorizationService authorization;
    private final AuditLog audit;

    private final IdempotencyGuard idempotency;

    RoleService(RoleRepository roles, RoleAssignmentRepository assignments,
                PermissionSyncService permissions, AuthorizationService authorization,
                AuditLog audit,
                IdempotencyGuard idempotency) {
        this.idempotency = idempotency;
        this.roles = roles;
        this.assignments = assignments;
        this.permissions = permissions;
        this.authorization = authorization;
        this.audit = audit;
    }

    /**
     * {@link #create} accepting an optional {@code Idempotency-Key} (core plan 19e): with a key, a
     * retry returns the first call's stored response instead of creating a duplicate or answering
     * that the code is taken; without one, exactly {@link #create}.
     */
    @Transactional
    public IdempotentResult<UUID> create(@Nullable String idempotencyKey, UUID organizationId, SaveRoleCommand command) {
        return idempotency.executeOptional("identity.role.create", idempotencyKey, authorization.current().id(),
                Map.of("organizationId", organizationId, "command", command), 201, UUID.class, () -> create(organizationId, command));
    }

    @Transactional
    public UUID create(UUID organizationId, SaveRoleCommand command) {
        CurrentUser actor = requireRoleManagement(organizationId);
        Set<String> requested = validatePermissions(command.permissionCodes());

        PrivilegeRules.requireMayGrantIdentityPermissions(actor, requested);
        PrivilegeRules.requireWithinActorPermissions(actor, requested);

        Code code = Code.of(command.code());
        if (roles.existsByCodeAndOrganizationId(code, organizationId)) {
            throw new DomainException(IdentityError.ROLE_CODE_TAKEN,
                    "Another role in this organization already uses the code " + code + ".");
        }
        requireCodeNotReserved(code);

        UUID id = roles.save(Role.create(organizationId, code, command.name(),
                command.description(), requested)).getId();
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
    /*
     * @param expectedVersion the version the caller's {@code If-Match} named. Compared here, inside
     *                        the writing transaction, because a comparison made in an earlier
     *                        read-only transaction cannot see a change committed between the two —
     *                        which is how two concurrent edits both used to succeed.
     */
    public void update(UUID organizationId, UUID roleId, long expectedVersion,
                       SaveRoleCommand command) {
        CurrentUser actor = requireRoleManagement(organizationId);
        Role role = requireWithin(organizationId, roleId);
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
        Role role = requireWithin(organizationId, roleId);

        PrivilegeRules.requireWithinActorPermissions(actor, role.getPermissionCodes());

        if (assignments.existsByRoleId(roleId)) {
            // Archiving underneath live assignments would silently strip permissions from whoever
            // holds it, with nothing to say so. Revoking first makes the loss deliberate.
            throw new DomainException(IdentityError.ROLE_IN_USE,
                    "The role is still assigned. Revoke those assignments first.");
        }

        role.archive();
    }

    /**
     * This organization's roles. A platform-wide role never appears here — {@code SUPER_ADMIN} is
     * reached by its known seeded code, the same way {@code BootstrapAdminService} already does,
     * not by browsing this listing.
     */
    @Transactional(readOnly = true)
    public CursorPage<Role> listActive(UUID organizationId, String cursor, int limit) {
        authorization.require(IdentityPermission.ROLE_READ, ScopeRef.organization(organizationId));
        int size = Cursor.limit(limit);
        List<String> after = Cursor.decode(cursor, "roles", 2);
        List<UUID> ids = roles.pageIds(LifecycleStatus.ACTIVE, organizationId,
                after == null ? null : Cursor.key(after.get(0), Code::of),
                after == null ? null : Cursor.uuid(after.get(1)), Limit.of(size + 1));
        // Two queries, not one: paging a fetch join pages in memory. ...WithPermissions, not
        // findAllById: the permission collection is eager, so that costs a select per role.
        Map<UUID, Role> loaded = new HashMap<>();
        roles.findAllWithPermissions(ids).forEach(role -> loaded.put(role.getId(), role));
        List<Role> ordered = ids.stream().map(loaded::get).toList();
        return CursorPage.of(ordered, size, role -> role,
                last -> Cursor.encode("roles", last.getCode(), last.getId()));
    }

    @Transactional(readOnly = true)
    public Role get(UUID organizationId, UUID roleId) {
        authorization.require(IdentityPermission.ROLE_READ, ScopeRef.organization(organizationId));
        return requireWithin(organizationId, roleId);
    }

    // ---------------------------------------------------------------- helpers

    /** R1: {@code ROLE_MANAGE}, never {@code ROLE_ASSIGN}. */
    private CurrentUser requireRoleManagement(UUID organizationId) {
        authorization.require(IdentityPermission.ROLE_MANAGE, ScopeRef.organization(organizationId));
        return authorization.current();
    }

    /**
     * The role, but only if it belongs to the organization the caller claimed authority over — the
     * second half of the same fix {@code UserService.requireWithin} already applies to accounts. A
     * role outside that organization, or a platform-wide one reached through this org-scoped path,
     * answers {@code ROLE_NOT_FOUND} — the same code and status as an id that never existed, so the
     * pair of answers does not become an oracle for which role ids are real (rule 16).
     */
    private Role requireWithin(UUID organizationId, UUID roleId) {
        return roles.findById(roleId)
                .filter(role -> role.belongsTo(organizationId))
                .orElseThrow(() -> new DomainException(IdentityError.ROLE_NOT_FOUND,
                        "No role with id " + roleId + "."));
    }

    /**
     * Refuses to let an organization-scoped role take a code that already belongs to a system
     * role — {@code SUPER_ADMIN} today, whatever else is seeded tomorrow.
     *
     * <p>Belt to the database's braces: {@code role_super_admin_code_is_system_only} already
     * refuses this at the schema level, so a bypass of this service could not create the row
     * either. This half exists so the refusal is a clean {@code IDENTITY.ROLE_CODE_RESERVED},
     * not a raw constraint violation surfacing as a generic conflict — and so the check runs
     * before {@code Role.create} rather than being discovered only at flush.
     *
     * <p><strong>The gap this closes:</strong> before this fix, an organization admin holding
     * {@code ROLE_MANAGE} + {@code ROLE_ASSIGN} could create a role coded {@code SUPER_ADMIN} in
     * their own organization — {@link #existsByCodeAndOrganizationId} above only checks
     * uniqueness *within* an organization, and plan 04's two partial unique indexes never checked
     * across the platform-wide/organization-scoped split. {@code PrincipalLookup} matched the
     * bypass on the role's code alone, so assigning that role made the recipient a genuine
     * platform super admin. See {@code PrincipalLookup.SUPER_ADMIN}'s javadoc for the full
     * incident; fixed there and here together, 2026-09-06.
     */
    private void requireCodeNotReserved(Code code) {
        if (roles.findByCode(code).filter(r -> r.isSystemRole()).isPresent()) {
            throw new DomainException(IdentityError.ROLE_CODE_RESERVED,
                    "The code " + code + " is reserved for a system role.");
        }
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
