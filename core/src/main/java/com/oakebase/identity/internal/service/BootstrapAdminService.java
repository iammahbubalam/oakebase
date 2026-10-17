package com.oakebase.identity.internal.service;

import com.oakebase.identity.internal.domain.Account;
import com.oakebase.identity.internal.domain.PasswordPolicy;
import com.oakebase.identity.internal.domain.RoleAssignment;
import com.oakebase.identity.internal.persistence.AccountRepository;
import com.oakebase.identity.internal.persistence.RoleAssignmentRepository;
import com.oakebase.identity.internal.persistence.RoleRepository;
import com.oakebase.organization.api.query.OrganizationQuery;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.security.PasswordHasher;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.shared.Code;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.UUID;

/**
 * Creates the first administrator, once, from the environment.
 *
 * <p><strong>Not a migration.</strong> A seeded account needs a password, and a password in a
 * migration is a password in the repository — readable by anyone who clones it, and permanent,
 * because a migration is never edited once it has run anywhere. Every system that ships with
 * {@code admin/admin} got there by finding that convenient.
 *
 * <p>It also does not invent one. A generated password printed to the log is a password in the log,
 * which is shipped somewhere less protected than the environment it came from. Absent variable
 * means <strong>no account is created</strong> and a warning is logged saying exactly that — the
 * deployment is unusable until someone sets it, which is the correct outcome and an obvious one.
 *
 * <p>Runs once. If any account exists it does nothing, so restarting cannot resurrect an
 * administrator that was deliberately disabled, and rotating the variable does not silently
 * re-create a second owner.
 */
@Service
class BootstrapAdminService {

    private static final Logger log = LoggerFactory.getLogger(BootstrapAdminService.class);

    private static final Code SUPER_ADMIN = Code.of("SUPER_ADMIN");

    private final AccountRepository accounts;
    private final RoleRepository roles;
    private final RoleAssignmentRepository assignments;
    private final OrganizationQuery organizations;
    private final PasswordHasher passwords;
    private final AuditLog audit;

    private final String username;
    private final String password;
    private final String organizationId;

    BootstrapAdminService(AccountRepository accounts, RoleRepository roles,
                          RoleAssignmentRepository assignments, OrganizationQuery organizations,
                          PasswordHasher passwords, AuditLog audit,
                          @Value("${oakebase.bootstrap.admin-username:admin}") String username,
                          @Value("${oakebase.bootstrap.admin-password:}") String password,
                          @Value("${oakebase.bootstrap.organization-id:}") String organizationId) {
        this.accounts = accounts;
        this.roles = roles;
        this.assignments = assignments;
        this.organizations = organizations;
        this.passwords = passwords;
        this.audit = audit;
        this.username = username;
        this.password = password;
        this.organizationId = organizationId;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void createIfNeeded() {
        if (accounts.count() > 0) {
            // Already bootstrapped. Not an error, and not a place to check anything else: a
            // restart must never resurrect an administrator someone deliberately disabled.
            return;
        }

        if (password == null || password.isBlank()) {
            log.warn("""
                    No administrator account exists and BOOTSTRAP_ADMIN_PASSWORD is not set, \
                    so none was created. Nobody can sign in until you set it and restart. \
                    There is deliberately no default and no generated password: a default is a \
                    published credential, and a generated one would have to be printed to this log.""");
            return;
        }

        UUID scope = resolveOrganization();
        if (scope == null) {
            log.warn("No active organization to scope the bootstrap administrator to; "
                    + "no account was created.");
            return;
        }

        UUID roleId = roles.findSystemRoleByCode(SUPER_ADMIN)
                .orElseThrow(() -> new IllegalStateException(
                        "the SUPER_ADMIN role is missing — V5__seed_identity.sql did not run"))
                .getId();

        // Warned about, not refused: refusing would stop a developer's `make run`. Whoever deploys is told in the log.
        PasswordPolicy.violation(password, username).ifPresent(reason -> log.warn(
                "The bootstrap administrator's password {}. Change it after the first sign-in.", reason));

        Account admin = accounts.save(
                Account.create(scope, username, passwords.hash(password), "Administrator"));
        assignments.save(RoleAssignment.grant(admin.getId(), roleId,
                ScopeRef.organization(scope), null));

        // grantedBy is null here and nowhere else: this grant predates every account that could
        // have made it. Worth recording precisely because it is the one grant nobody authorised.
        audit.record("IDENTITY.BOOTSTRAP_ADMIN_CREATED", "ACCOUNT", admin.getId(),
                Map.of("username", admin.getUsername(), "organizationId", scope.toString()));

        log.warn("Created the bootstrap administrator '{}'. Change this password after signing in, "
                + "and remove BOOTSTRAP_ADMIN_PASSWORD from the environment.", admin.getUsername());
    }

    /**
     * The organization seeded by {@code V3__seed_organization.sql}, at a fixed id.
     *
     * <p>Named through {@code api/query} rather than read from {@code organization}'s tables: the
     * id is a constant, but whether it is <em>active</em> is that module's answer to give.
     * {@code BOOTSTRAP_ORGANIZATION_ID} overrides it for a deployment that seeded its own.
     */
    private static final UUID SEEDED_ORGANIZATION =
            UUID.fromString("01900000-0000-7000-8000-000000000001");

    private UUID resolveOrganization() {
        UUID candidate = organizationId == null || organizationId.isBlank()
                ? SEEDED_ORGANIZATION
                : UUID.fromString(organizationId);

        return organizations.existsAndActive(candidate) ? candidate : null;
    }
}
