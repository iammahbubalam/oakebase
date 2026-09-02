package com.oakebase.identity.internal.service;

import com.oakebase.identity.internal.domain.Account;
import com.oakebase.identity.internal.error.IdentityError;
import com.oakebase.identity.internal.permission.IdentityPermission;
import com.oakebase.identity.internal.persistence.AccountRepository;
import com.oakebase.identity.internal.service.command.CreateUserCommand;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.PasswordHasher;
import com.oakebase.platform.api.security.ScopeRef;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Creating and administering staff accounts.
 *
 * <p>An account by itself grants nothing — it can sign in and do nothing at all until a role is
 * assigned to it. That separation is deliberate: creating people and granting them authority are
 * different acts, needing different permissions, and usually done by different people.
 */
@Service
public class UserService {

    private final AccountRepository accounts;
    private final RefreshTokenService sessions;
    private final PasswordHasher passwords;
    private final AuthorizationService authorization;

    UserService(AccountRepository accounts, RefreshTokenService sessions,
                PasswordHasher passwords, AuthorizationService authorization) {
        this.accounts = accounts;
        this.sessions = sessions;
        this.passwords = passwords;
        this.authorization = authorization;
    }

    @Transactional
    public Account create(UUID organizationId, CreateUserCommand command) {
        authorization.require(IdentityPermission.USER_MANAGE, ScopeRef.organization(organizationId));

        // Hash first: the aggregate never sees a raw password, so it cannot accidentally log,
        // store or compare one. The strength rule lives with the hasher, where the cost of a
        // weak password is actually paid.
        String hash = passwords.hash(command.password());

        Account account = Account.create(command.username(), hash, command.displayName());

        if (accounts.existsByUsername(account.getUsername())) {
            throw new DomainException(IdentityError.USERNAME_TAKEN,
                    "The username " + account.getUsername() + " is already in use.");
        }
        return accounts.save(account);
    }

    /**
     * Sets a new password and <strong>ends every session the account has</strong>.
     *
     * <p>The revocation is the point, not a courtesy. A password is changed because it may be known
     * to someone else; leaving thirty-day refresh tokens alive would mean the person who knew the
     * old password keeps their access for a month regardless.
     */
    @Transactional
    public void changePassword(UUID organizationId, UUID accountId, String newPassword) {
        authorization.require(IdentityPermission.USER_MANAGE, ScopeRef.organization(organizationId));

        Account account = require(accountId);
        account.changePassword(passwords.hash(newPassword));
        sessions.revokeAllSessions(accountId);
    }

    /** Disabling also ends every session: a dismissal that takes a month to apply is not one. */
    @Transactional
    public void disable(UUID organizationId, UUID accountId) {
        authorization.require(IdentityPermission.USER_MANAGE, ScopeRef.organization(organizationId));

        require(accountId).disable();
        sessions.revokeAllSessions(accountId);
    }

    @Transactional
    public void enable(UUID organizationId, UUID accountId) {
        authorization.require(IdentityPermission.USER_MANAGE, ScopeRef.organization(organizationId));
        require(accountId).enable();
    }

    @Transactional(readOnly = true)
    public List<Account> list(UUID organizationId) {
        authorization.require(IdentityPermission.USER_READ, ScopeRef.organization(organizationId));
        return accounts.findAll();
    }

    @Transactional(readOnly = true)
    public Account get(UUID organizationId, UUID accountId) {
        authorization.require(IdentityPermission.USER_READ, ScopeRef.organization(organizationId));
        return require(accountId);
    }

    private Account require(UUID accountId) {
        return accounts.findById(accountId).orElseThrow(() ->
                new DomainException(IdentityError.ACCOUNT_NOT_FOUND,
                        "No account with id " + accountId + "."));
    }
}
