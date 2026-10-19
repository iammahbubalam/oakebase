package com.oakebase.identity.internal.service;

import com.oakebase.identity.internal.domain.Account;
import com.oakebase.identity.internal.domain.AccountPrivileges;
import com.oakebase.identity.internal.domain.Role;
import com.oakebase.identity.internal.domain.RoleAssignment;
import com.oakebase.identity.internal.persistence.AccountRepository;
import com.oakebase.identity.internal.persistence.RoleAssignmentRepository;
import com.oakebase.identity.internal.persistence.RoleRepository;
import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.Grant;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.shared.LifecycleStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Reads a staff account and the grants it currently holds.
 *
 * <p>The work behind {@code IdentityPrincipalResolver}, which is the {@code PrincipalResolver}
 * adapter and lives in {@code internal.security} with every other implementation of a
 * {@code platform.api.security} contract. The two are split because the transaction belongs in the
 * application service — rule 5 — while the adapter's job is to say which realm it serves. Keeping
 * both in one class would mean either an SPI implementation sitting among application services, or
 * a transaction annotation outside the one package allowed to hold one.
 *
 * <p>Runs on <strong>every authenticated request</strong>, which is the point. Packing grants into
 * the access token would be one fewer query and would mean a dismissed employee kept their
 * permissions until it expired — up to fifteen minutes of access after being locked out. Reading
 * them here makes revocation take effect on the next request. Two indexed queries at this volume is
 * the right price for that.
 *
 * <p>The realm split lives in {@link #type()}: this resolver answers for {@code STAFF} only. When
 * {@code ecom} arrives it registers its own for {@code CUSTOMER} and <em>computes</em> grants from
 * the customer's id rather than storing rows, so fifty thousand customers create no assignments and
 * need no administration. Neither resolver knows the other exists.
 */
@Service
public class PrincipalLookup {

    /**
     * The role whose holder bypasses permission checks — an explicit branch in
     * {@code AuthorizationServiceImpl}, not a role that happens to hold every permission (a role
     * listing them all would silently miss a new module's permissions until someone remembered to
     * add them). Plan 02 §9.
     *
     * <p><strong>Matched by code alone once, and that was a privilege-escalation hole.</strong>
     * Plan 04 replaced the single global {@code UNIQUE(code)} on {@code identity.role} with two
     * partial indexes — one unique among platform-wide roles, one unique per organization — so
     * that "CASHIER" in org A and "CASHIER" in org B can coexist. That also meant nothing stopped
     * an <em>organization-scoped</em> role from taking the code {@code SUPER_ADMIN}. An org admin
     * holding {@code ROLE_MANAGE}+{@code ROLE_ASSIGN} could create exactly that role, assign it to
     * an accomplice, and the check below — matching on {@code role.getCode()} only — made that
     * accomplice a genuine platform super admin. Proven with a temporary test during the
     * definition-of-done audit dated 2026-09-06.
     *
     * <p>The fix is {@link #isGenuineSuperAdmin}: {@code RoleService.create} can never produce a
     * {@link Role#isSystemRole()} row — there is no endpoint for it, only {@code V5__seed_identity.
     * sql}'s {@code Role.createSystem} call does — so requiring {@code isSystemRole()} closes the
     * hole no matter what code an attacker's role carries. {@code isPlatformWide()} and an
     * {@code ACTIVE} status check are added for the same reason every invariant here gets belt and
     * braces: {@code role_organization_matches_system_flag} already ties {@code isSystemRole()} to
     * {@code isPlatformWide()} at the database level, and {@code role_super_admin_code_is_system_only}
     * (added in the same fix) reserves this code for a system role even against a bug that bypasses
     * the service entirely.
     */
    private static final String SUPER_ADMIN = "SUPER_ADMIN";

    private final AccountRepository accounts;
    private final RoleAssignmentRepository assignments;
    private final RoleRepository roles;

    PrincipalLookup(AccountRepository accounts, RoleAssignmentRepository assignments,
                    RoleRepository roles) {
        this.accounts = accounts;
        this.assignments = assignments;
        this.roles = roles;
    }

    @Transactional(readOnly = true)
    public Optional<CurrentUser> resolve(UUID principalId) {
        if (principalId == null) {
            return Optional.empty();
        }

        Account account = accounts.findById(principalId).orElse(null);

        // Empty, never an exception: absence is the answer, and every one of these must deny.
        // This is the check that makes revocation immediate — a disabled or locked account stops
        // being able to act on its next request, not when its token happens to expire.
        if (account == null || !account.canAuthenticate()) {
            return Optional.empty();
        }

        List<RoleAssignment> held = assignments.findByAccountId(principalId);
        Map<UUID, Role> byId = rolesFor(held);

        boolean superAdmin = held.stream()
                .map(assignment -> byId.get(assignment.getRoleId()))
                .anyMatch(PrincipalLookup::isGenuineSuperAdmin);

        Set<Grant> grants = new HashSet<>();
        for (RoleAssignment assignment : held) {
            Role role = byId.get(assignment.getRoleId());
            // An archived role grants nothing. Archiving is how a role is withdrawn from everyone
            // at once without hunting down every assignment that references it.
            if (role == null || role.getStatus() != LifecycleStatus.ACTIVE) {
                continue;
            }
            for (String permissionCode : role.getPermissionCodes()) {
                grants.add(new Grant(permissionCode, assignment.scope()));
            }
        }

        return Optional.of(new CurrentUser(account.getId(), PrincipalType.STAFF,
                account.getDisplayName(), superAdmin, grants));
    }

    /**
     * Whether holding this role grants the platform-wide bypass — see {@link #SUPER_ADMIN}'s
     * javadoc for the incident this replaced a weaker check for.
     *
     * <p>{@code isSystemRole()} is the load-bearing check: no application code path can ever
     * produce a role with this flag set, only {@code V5__seed_identity.sql}. {@code isPlatformWide()}
     * and the {@code ACTIVE} status are checked too — belt and braces, not redundant with
     * {@code isSystemRole()} alone, since a future migration or repair script could in principle
     * touch one without the other even though today's schema ties them together.
     */
    private static boolean isGenuineSuperAdmin(Role role) {
        return isSuperAdminRole(role) && role.getStatus() == LifecycleStatus.ACTIVE;
    }

    /**
     * Is this the seeded SUPER_ADMIN role - whatever its status? What makes it <em>permanent</em> (the owner's rule of 2026-10-20:
     * {@code RoleAssignmentService.revoke} never withdraws it) must not lapse because someone archived the role by a path nobody
     * foresaw, so unlike {@link #isGenuineSuperAdmin} this does not look at the status.
     */
    static boolean isSuperAdminRole(Role role) {
        return role != null
                && role.isSystemRole()
                && role.isPlatformWide()
                && SUPER_ADMIN.equals(role.getCode().value());
    }

    /**
     * What these accounts hold, whether or not they can sign in (core plan 38) - for the question "may the caller administer
     * this account", which a disabled or locked account must not dodge. Two queries however many accounts: their assignments,
     * then every role they name with its permissions. Roles count whatever their status; see {@link AccountPrivileges}.
     */
    @Transactional(readOnly = true)
    public Map<UUID, AccountPrivileges> privilegesOf(Collection<UUID> accountIds) {
        if (accountIds.isEmpty()) {
            return Map.of();
        }
        List<RoleAssignment> held = assignments.findByAccountIdIn(accountIds);
        Map<UUID, Role> byId = rolesFor(held);

        Map<UUID, Set<Grant>> grants = new HashMap<>();
        Set<UUID> superAdmins = new HashSet<>();
        for (RoleAssignment assignment : held) {
            Role role = byId.get(assignment.getRoleId());
            if (role == null) {
                continue;
            }
            // Status-blind on purpose, like the SQL that hides super admins from lists: this answers "does it HOLD the owner's
            // role", and an archived or disabled one must not look like an ordinary account (only isGenuineSuperAdmin, which
            // decides who may bypass checks, looks at the status).
            if (isSuperAdminRole(role)) {
                superAdmins.add(assignment.getAccountId());
            }
            Set<Grant> mine = grants.computeIfAbsent(assignment.getAccountId(), id -> new HashSet<>());
            for (String permissionCode : role.getPermissionCodes()) {
                mine.add(new Grant(permissionCode, assignment.scope()));
            }
        }
        Map<UUID, AccountPrivileges> result = new HashMap<>();
        for (UUID id : accountIds) {
            result.put(id, new AccountPrivileges(superAdmins.contains(id), grants.getOrDefault(id, Set.of())));
        }
        return result;
    }

    /** One query for every role held, permissions included — see {@code RoleRepository}. */
    private Map<UUID, Role> rolesFor(List<RoleAssignment> held) {
        Set<UUID> roleIds = new HashSet<>();
        held.forEach(assignment -> roleIds.add(assignment.getRoleId()));

        Map<UUID, Role> byId = new HashMap<>();
        // findAllWithPermissions, not findAllById: the latter costs one extra query per role
        // to populate the eager permission collection. See RoleRepository.
        roles.findAllWithPermissions(roleIds).forEach(role -> byId.put(role.getId(), role));
        return byId;
    }
}
