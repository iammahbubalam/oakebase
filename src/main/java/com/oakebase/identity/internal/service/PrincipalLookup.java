package com.oakebase.identity.internal.service;

import com.oakebase.identity.internal.domain.Account;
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
     * The role whose holder bypasses permission checks. Matched by code because the bypass is an
     * explicit branch in {@code AuthorizationServiceImpl}, not a role that happens to hold every
     * permission — a role listing them all would silently miss a new module's permissions until
     * someone remembered to add them. Plan 02 §9.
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
                .anyMatch(role -> role != null && SUPER_ADMIN.equals(role.getCode().value()));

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
