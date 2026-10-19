package com.oakebase.identity.internal.service;

import com.oakebase.identity.internal.domain.Account;
import com.oakebase.identity.internal.domain.PasswordPolicy;
import com.oakebase.identity.internal.error.IdentityError;
import com.oakebase.identity.internal.permission.IdentityPermission;
import com.oakebase.identity.internal.persistence.AccountRepository;
import com.oakebase.identity.internal.service.command.CreateUserCommand;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.PasswordHasher;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.platform.api.web.Cursor;
import com.oakebase.platform.api.web.SearchText;
import com.oakebase.platform.api.web.CursorPage;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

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

    private final IdempotencyGuard idempotency;
    private final AccountAccess access;

    UserService(AccountRepository accounts, RefreshTokenService sessions,
                PasswordHasher passwords, AuthorizationService authorization,
                IdempotencyGuard idempotency, AccountAccess access) {
        this.access = access;
        this.idempotency = idempotency;
        this.accounts = accounts;
        this.sessions = sessions;
        this.passwords = passwords;
        this.authorization = authorization;
    }

    /**
     * {@link #create(UUID, CreateUserCommand)} accepting an optional {@code Idempotency-Key} (core plan
     * 19e). The stored response is whatever {@code toResponse} makes of the account — the caller's
     * view, which carries no password; the request, password included, is only ever hashed by the
     * guard to recognise a replay, never stored.
     */
    @Transactional
    public <T> IdempotentResult<T> create(@Nullable String idempotencyKey, UUID organizationId,
                                          CreateUserCommand command, Class<T> responseType,
                                          Function<Account, T> toResponse) {
        return idempotency.executeOptional("identity.user.create", idempotencyKey, authorization.current().id(),
                Map.of("organizationId", organizationId, "command", command), 201, responseType,
                () -> toResponse.apply(create(organizationId, command)));
    }

    @Transactional
    public Account create(UUID organizationId, CreateUserCommand command) {
        authorization.require(IdentityPermission.USER_MANAGE, ScopeRef.organization(organizationId));

        // The policy first (core plan 33): the quality rules need the username, which the hasher does not know. Then
        // hash: the aggregate never sees a raw password, so it cannot accidentally log, store or compare one. The
        // hasher keeps its own technical limits (5..72 bytes) as a backstop.
        PasswordPolicy.require(command.password(), command.username());
        String hash = passwords.hash(command.password());

        Account account = Account.create(organizationId, command.username(), hash,
                command.displayName());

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

        Account account = requireWithin(organizationId, accountId);
        access.requireMayAdminister(accountId, "PASSWORD_RESET");
        PasswordPolicy.require(newPassword, account.getUsername());
        account.changePassword(passwords.hash(newPassword));
        sessions.revokeAllSessions(accountId);
    }

    /** Disabling also ends every session: a dismissal that takes a month to apply is not one. */
    @Transactional
    public void disable(UUID organizationId, UUID accountId) {
        authorization.require(IdentityPermission.USER_MANAGE, ScopeRef.organization(organizationId));

        Account account = requireWithin(organizationId, accountId);
        access.requireMayAdminister(accountId, "DISABLE");
        // Nobody disables the account they are using: a stolen session or a slip would lock the sender out for good - and for the
        // only super admin, lock the platform out of its owner (only a database edit recovers it). Another administrator can do it.
        if (accountId.equals(authorization.current().id())) {
            throw new DomainException(IdentityError.CANNOT_DISABLE_SELF, "You cannot disable your own account.");
        }
        account.disable();
        sessions.revokeAllSessions(accountId);
    }

    @Transactional
    public void enable(UUID organizationId, UUID accountId) {
        authorization.require(IdentityPermission.USER_MANAGE, ScopeRef.organization(organizationId));
        Account account = requireWithin(organizationId, accountId);
        access.requireMayAdminister(accountId, "ENABLE");
        account.enable();
    }

    /**
     * Staff of one organization, in username order (the cursor's order).
     *
     * <p>Was {@code accounts.findAll()}: every account in the deployment, in whatever order
     * Postgres returned them, with no limit. Two problems in one line — it leaked other
     * organizations' staff to anyone holding {@code USER_READ} anywhere, and it is the admin
     * screen's default load with nothing bounding it.
     *
     * <p>The page size is capped rather than trusted. Cursor pagination (spec §13.1) is still
     * owed across the API; this is the bound that keeps the endpoint honest until it arrives.
     */
    @Transactional(readOnly = true)
    public CursorPage<Entry> list(UUID organizationId, @Nullable String q, String cursor, int limit) {
        authorization.require(IdentityPermission.USER_READ, ScopeRef.organization(organizationId));

        int size = Cursor.limit(limit);
        List<String> after = Cursor.decode(cursor, "users", 2);
        String afterUsername = after == null ? null : after.get(0);
        UUID afterId = after == null ? null : Cursor.uuid(after.get(1));
        String search = SearchText.normalize(q);
        // R6: a super admin is not listed for anyone but another super admin (core plan 38).
        boolean includeSuperAdmins = authorization.current().superAdmin();
        List<Account> fetched = search == null
                ? accounts.page(organizationId, afterUsername, afterId, size + 1, includeSuperAdmins)
                : accounts.search(organizationId, SearchText.contains(search), afterUsername, afterId, size + 1,
                        includeSuperAdmins);
        // One lookup for the page: which of these the caller may administer (the screens offer actions only for those).
        Set<UUID> administrable = access.administrableAmong(fetched.stream().map(Account::getId).toList());
        return CursorPage.of(fetched, size, account -> new Entry(account, administrable.contains(account.getId())),
                last -> Cursor.encode("users", last.getUsername(), last.getId()));
    }

    /**
     * Ends every session this account holds. Scoped like the rest: the account must be inside the
     * organization the caller claims authority over, or it answers as though it does not exist.
     *
     * @return how many sessions were live
     */
    @Transactional
    public int revokeSessions(UUID organizationId, UUID accountId) {
        authorization.require(IdentityPermission.SESSION_REVOKE,
                ScopeRef.organization(organizationId));

        Account account = requireWithin(organizationId, accountId);
        access.requireMayAdminister(accountId, "REVOKE_SESSIONS");
        return sessions.revokeAllSessions(account.getId());
    }

    /**
     * The organization the caller's own staff account belongs to — what {@code /me} names (core
     * plan 18, G). Takes no id, so it can only ever answer about the caller.
     *
     * <p><strong>No permission check, deliberately.</strong> {@code GET /organizations} lists only
     * organizations where the caller holds {@code ORGANIZATION.READ} at organization scope, so a
     * storekeeper whose grants are all at one warehouse sees none — and would have no organization
     * id to send in any request. Naming the caller's own organization reveals nothing their grants
     * do not already imply. Empty for a {@code CUSTOMER} principal, which has no staff account.
     */
    @Transactional(readOnly = true)
    public Optional<UUID> ownOrganizationId() {
        CurrentUser caller = authorization.current();
        if (caller.type() != PrincipalType.STAFF) {
            return Optional.empty();
        }
        return accounts.findOrganizationIdById(caller.id());
    }

    @Transactional(readOnly = true)
    public Entry get(UUID organizationId, UUID accountId) {
        authorization.require(IdentityPermission.USER_READ, ScopeRef.organization(organizationId));
        Account account = requireWithin(organizationId, accountId);
        // R6 and R5 in one lookup: not found when hidden from the caller, else whether the caller may administer it.
        return new Entry(account, access.manageableOrNotFound(accountId));
    }

    /**
     * An account as the caller sees it: {@code manageable} says whether they may reset its password, disable or enable it, end
     * its sessions and revoke its roles (rule R5) - so a screen offers only what the server would allow.
     */
    public record Entry(Account account, boolean manageable) {
    }

    /**
     * The account, but only if it sits inside the organization the caller claimed authority over.
     *
     * <p>This is the second half of rule 12, and the half that was missing. {@code require(...)}
     * above proves the caller holds {@code USER_MANAGE} <em>somewhere</em> — specifically in the
     * organization they named in the query string, which is their own, so it always passed. It
     * proved nothing about the account being acted on, because both ids arrived from the caller
     * and nothing related them. An administrator of organization A could send their own
     * organization id together with organization B's super admin id and reset that password.
     *
     * <p>An account outside the caller's organization answers {@code ACCOUNT_NOT_FOUND} — the same
     * code and status as an id that never existed. Rule 16: telling the two apart turns the
     * endpoint into an oracle for which account ids are real.
     */
    private Account requireWithin(UUID organizationId, UUID accountId) {
        return accounts.findById(accountId)
                .filter(account -> account.belongsTo(organizationId))
                .orElseThrow(() -> new DomainException(IdentityError.ACCOUNT_NOT_FOUND,
                        "No account with id " + accountId + "."));
    }
}
