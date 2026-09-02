package com.oakebase.identity.internal.service;

import com.oakebase.identity.internal.domain.Account;
import com.oakebase.identity.internal.error.IdentityError;
import com.oakebase.identity.internal.persistence.AccountRepository;
import com.oakebase.identity.internal.service.command.LoginCommand;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.security.PasswordHasher;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Signing in.
 *
 * <p>The rules about <em>whether</em> an account may authenticate — lockout thresholds, expired
 * locks, disabled accounts — live in the {@link Account} aggregate. This service decides nothing;
 * it orchestrates, owns the transaction, and issues the token.
 *
 * <p>Three properties matter more than the happy path, and each is a deliberate cost:
 *
 * <ul>
 *   <li><strong>Every failure answers identically.</strong> No such username, wrong password,
 *       disabled, locked — one error code, one message. Anything else turns a login form into a
 *       tool for listing valid usernames.</li>
 *   <li><strong>Every failure costs the same time.</strong> A missing username still pays for one
 *       BCrypt comparison. Without it, "no such user" returns in a millisecond and "wrong password"
 *       in a quarter of a second, and the difference is measurable over the network — the identical
 *       error message would be undone by a stopwatch.</li>
 *   <li><strong>A failed attempt is written down.</strong> The counter is on the row, so it survives
 *       a restart; an in-memory counter would reset every attacker's progress at each deploy.</li>
 * </ul>
 */
@Service
public class AuthenticationService {

    private static final Logger log = LoggerFactory.getLogger(AuthenticationService.class);

    /** Five is enough to absorb honest mistakes and far too few to search a password space. */
    private static final int MAX_FAILED_ATTEMPTS = 5;

    /**
     * Long enough to make guessing hopeless — five attempts per quarter hour — and short enough
     * that a locked-out driver is working again within one delivery stop, without a phone call.
     */
    private static final Duration LOCK_DURATION = Duration.ofMinutes(15);

    private final AccountRepository accounts;
    private final LoginAttempts attempts;
    private final RefreshTokenService sessions;
    private final AuditLog audit;
    private final PasswordHasher passwords;
    private final TokenIssuer tokens;

    /**
     * A real BCrypt hash of a value nobody knows, compared against when the username does not
     * exist. It must be a genuine hash of the configured cost: comparing against a constant string
     * would return immediately and reintroduce exactly the timing difference this defends against.
     */
    private final String dummyHash;

    AuthenticationService(AccountRepository accounts, LoginAttempts attempts,
                          RefreshTokenService sessions, PasswordHasher passwords,
                          TokenIssuer tokens, AuditLog audit) {
        this.accounts = accounts;
        this.attempts = attempts;
        this.sessions = sessions;
        this.audit = audit;
        this.passwords = passwords;
        this.tokens = tokens;
        this.dummyHash = passwords.hash(UUID.randomUUID().toString());
    }

    /**
     * <p>Deliberately <strong>not</strong> {@code @Transactional}. A login is not one atomic unit of
     * work: the failure path has to commit the attempt counter while still rejecting the caller,
     * and a surrounding transaction would roll that write back along with the rejection — leaving
     * an account that can never lock. The two writes it does make each own their transaction, in
     * {@link LoginAttempts}. This is the documented exception to "one command, one transaction".
     *
     * @throws DomainException {@code IDENTITY.INVALID_CREDENTIALS} for every failure alike
     */
    public LoginResult login(LoginCommand command) {
        // Checked before anything else, and before any account is looked up: a refresh token bound
        // to nothing is not bound, and discovering that at the point of issue would mean a
        // successful password check followed by a failure, which reads to the user as a wrong
        // password.
        if (command.deviceId() == null || command.deviceId().isBlank()) {
            throw new DomainException(IdentityError.DEVICE_ID_REQUIRED,
                    "An X-Device-Id header is required.");
        }

        String username = normalise(command.username());
        Optional<Account> found = accounts.findByUsername(username);

        if (found.isEmpty()) {
            // Pay the hashing cost anyway, then fail. See the class comment.
            passwords.matches(command.password(), dummyHash);
            log.info("login rejected: no such username");
            // The username is recorded, the password never is. Repeated failures against names
            // that do not exist is what a credential-stuffing run looks like from the inside.
            audit.record("IDENTITY.LOGIN_FAILED",
                    Map.of("username", username, "reason", "NO_SUCH_ACCOUNT"));
            throw invalidCredentials();
        }

        Account account = found.get();

        // Asked before the password is checked, but the password is still verified below on the
        // failure path — a disabled account must not be a faster answer than a wrong password.
        boolean permitted = account.canAuthenticate();
        boolean correct = passwords.matches(command.password(), account.getPasswordHash());

        if (!correct) {
            // Committed in its own transaction, precisely so it survives the exception below.
            boolean nowLocked = attempts.recordFailure(
                    account.getId(), MAX_FAILED_ATTEMPTS, LOCK_DURATION);
            audit.record("IDENTITY.LOGIN_FAILED", "ACCOUNT", account.getId(),
                    Map.of("username", username, "reason", "WRONG_PASSWORD",
                            "locked", nowLocked));
            if (nowLocked) {
                log.warn("account locked after {} failed attempts: {}",
                        MAX_FAILED_ATTEMPTS, account.getId());
                audit.record("IDENTITY.ACCOUNT_LOCKED", "ACCOUNT", account.getId(),
                        Map.of("username", username, "afterAttempts", MAX_FAILED_ATTEMPTS));
            }
            throw invalidCredentials();
        }

        if (!permitted) {
            // Correct password, but the account is disabled or still inside a lock window. The
            // caller is told nothing more than a wrong password would have told them.
            log.info("login rejected for an account that may not authenticate: {}", account.getId());
            // The real reason, kept where an administrator can see it. The caller is told nothing
            // more than a wrong password would have told them.
            audit.record("IDENTITY.LOGIN_FAILED", "ACCOUNT", account.getId(),
                    Map.of("username", username, "reason", account.getStatus().name()));
            throw invalidCredentials();
        }

        attempts.recordSuccess(account.getId());

        String refreshToken = sessions.issue(account.getId(), command.deviceId(),
                command.deviceLabel(), command.ip());

        log.info("login succeeded: {}", account.getId());
        audit.record("IDENTITY.LOGIN_SUCCEEDED", "ACCOUNT", account.getId(),
                Map.of("username", username, "device", String.valueOf(command.deviceLabel())));

        return new LoginResult(tokens.issue(PrincipalType.STAFF, account.getId()), refreshToken,
                account.getId(), account.getDisplayName());
    }

    /**
     * Exchanges a refresh token for a new access token, and rotates the refresh token itself.
     *
     * <p>The account is re-checked here, not only at login. A token issued to someone who has since
     * been dismissed must stop working, and thirty days is far too long to wait for expiry.
     *
     * @throws DomainException {@code IDENTITY.INVALID_SESSION} for every failure alike
     */
    public LoginResult refresh(String presentedToken, String deviceId, String ip) {
        if (presentedToken == null || presentedToken.isBlank()
                || deviceId == null || deviceId.isBlank()) {
            throw new DomainException(IdentityError.INVALID_SESSION,
                    "This session is no longer valid. Sign in again.");
        }

        RefreshTokenService.Rotation rotation = sessions.rotate(presentedToken, deviceId, ip);

        Account account = accounts.findById(rotation.accountId()).orElse(null);
        if (account == null || !account.canAuthenticate()) {
            // Disabled, locked or deleted since the session began. End every session it has: the
            // holder is no longer someone this system serves.
            sessions.revokeAllSessions(rotation.accountId());
            log.info("refresh rejected for an account that may no longer act: {}",
                    rotation.accountId());
            throw new DomainException(IdentityError.INVALID_SESSION,
                    "This session is no longer valid. Sign in again.");
        }

        return new LoginResult(tokens.issue(PrincipalType.STAFF, account.getId()),
                rotation.refreshToken(), account.getId(), account.getDisplayName());
    }

    /**
     * Lower-cased here as well as in the aggregate. The aggregate normalises on creation; a lookup
     * has no aggregate yet, and {@code findByUsername} is an exact match against a stored value.
     */
    private static String normalise(String username) {
        return username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
    }

    private static DomainException invalidCredentials() {
        return new DomainException(IdentityError.INVALID_CREDENTIALS,
                "The username or password is incorrect.");
    }

    /**
     * What a successful sign-in or refresh produces.
     *
     * @param refreshToken raw, and returned exactly once. Only its hash is stored, so it cannot be
     *                     recovered later — by this system or by anyone reading its database.
     */
    public record LoginResult(String accessToken, String refreshToken, UUID accountId,
                              String displayName) {
    }
}
