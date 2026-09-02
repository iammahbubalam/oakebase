package com.oakebase.identity.internal.domain;

import com.oakebase.platform.api.jpa.AuditableEntity;
import com.oakebase.shared.Text;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * A staff login.
 *
 * <p>Holds <em>who</em> someone is and whether they may sign in. It holds no roles: those are
 * separate {@link RoleAssignment} rows, because a role is scoped and a user may hold several. A
 * collection here would make every login load every assignment, and make granting a role a write
 * to the account aggregate.
 *
 * <p>Extends {@link AuditableEntity} rather than {@code LifecycleEntity}: an account has no
 * {@code Code}, and its lifecycle has a third state — locked — that master data does not.
 *
 * <p>The lockout counters live on the row rather than in memory so they survive a restart.
 * Otherwise a redeploy silently resets every attacker's counter.
 */
@Entity
@Table(name = "account", schema = "identity")
public class Account extends AuditableEntity {

    /** Immutable: it appears in audit entries, and changing it would rewrite who did what. */
    /**
     * The organization this account belongs to. Immutable, like the username and for the same
     * reason: it is what past audit entries were attributable within, and moving the account would
     * rewrite that. A person who works for two organizations holds two accounts.
     */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "username", nullable = false, length = 50, updatable = false)
    private String username;

    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    @Column(name = "display_name", nullable = false, length = 200)
    private String displayName;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private AccountStatus status;

    @Column(name = "failed_attempts", nullable = false)
    private short failedAttempts;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    @Column(name = "last_login_at")
    private Instant lastLoginAt;

    protected Account() {
    }

    private Account(UUID organizationId, String username, String passwordHash,
                    String displayName) {
        this.organizationId = Objects.requireNonNull(organizationId, "organizationId");
        this.username = normalisedUsername(username);
        this.passwordHash = Text.required(passwordHash, "passwordHash");
        this.displayName = Text.required(displayName, "displayName");
        this.status = AccountStatus.ACTIVE;
        this.failedAttempts = 0;
    }

    /**
     * @param passwordHash already hashed. This aggregate never sees a raw password, so it cannot
     *                     accidentally log, store or compare one.
     */
    public static Account create(UUID organizationId, String username, String passwordHash,
                                 String displayName) {
        return new Account(organizationId, username, passwordHash, displayName);
    }

    // ---------------------------------------------------------------- authentication

    /**
     * Whether this account may sign in <em>now</em>. A lock that has expired is not a lock — the
     * status is corrected on the next successful attempt rather than by a scheduled job, so there
     * is no window in which a job's lateness keeps someone out.
     */
    public boolean canAuthenticate() {
        if (status == AccountStatus.LOCKED && lockExpired()) {
            return true;
        }
        return status.canAuthenticate();
    }

    /**
     * Fails <strong>closed</strong>. A row marked {@code LOCKED} with no {@code locked_until} is
     * treated as still locked, not as unlocked.
     *
     * <p>That combination should not occur — every path that sets {@code LOCKED} sets the deadline
     * with it — but "should not occur" is exactly the state a repair script, a partial restore or a
     * future migration produces. Reading a missing deadline as "the lock has expired" would turn
     * any such accident into an open account, silently. An administrator clears it with
     * {@link #enable()}, which is deliberate and leaves a trace.
     */
    private boolean lockExpired() {
        return lockedUntil != null && lockedUntil.isBefore(Instant.now());
    }

    /** Clears the failure count: a lockout counts consecutive failures, not lifetime ones. */
    public void recordSuccessfulLogin() {
        this.failedAttempts = 0;
        this.lockedUntil = null;
        this.lastLoginAt = Instant.now();
        if (status == AccountStatus.LOCKED) {
            this.status = AccountStatus.ACTIVE;
        }
    }

    /**
     * @return true if this failure locked the account, so the caller can audit the lockout rather
     *         than inferring it
     */
    public boolean recordFailedLogin(int maxAttempts, java.time.Duration lockFor) {
        // A disabled account must not be lockable: it is already denied, and incrementing here
        // would let an attacker discover that the username exists by watching for a lock.
        if (status == AccountStatus.DISABLED) {
            return false;
        }
        // An expired lock is spent, and clearing it here is not cosmetic. Without this the counter
        // is a lifetime tally rather than a consecutive one, so an attacker who never guesses the
        // password can still lock the owner out permanently: after the first lockout, one wrong
        // password every fifteen minutes re-trips the threshold immediately, forever.
        if (status == AccountStatus.LOCKED && lockExpired()) {
            this.status = AccountStatus.ACTIVE;
            this.failedAttempts = 0;
            this.lockedUntil = null;
        }
        this.failedAttempts++;
        if (failedAttempts >= maxAttempts) {
            this.status = AccountStatus.LOCKED;
            this.lockedUntil = Instant.now().plus(lockFor);
            return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- administration

    /** @param passwordHash already hashed */
    public void changePassword(String passwordHash) {
        this.passwordHash = Text.required(passwordHash, "passwordHash");
        // Caller revokes the token families. Not done here: this aggregate does not own sessions,
        // and reaching into another table from an entity is how transaction boundaries get lost.
    }


    public void disable() {
        this.status = AccountStatus.DISABLED;
    }

    /** Also clears a lockout: an administrator re-enabling an account means it is usable. */
    public void enable() {
        this.status = AccountStatus.ACTIVE;
        this.failedAttempts = 0;
        this.lockedUntil = null;
    }

    // ---------------------------------------------------------------- accessors

    /**
     * Whether this account sits inside the organization a caller is claiming authority over.
     *
     * <p>Asked by every administrative operation, because holding {@code USER_MANAGE} somewhere is
     * not the same as holding it over <em>this</em> account. Before this existed, an administrator
     * of one organization could pass their own organization id together with any account id in the
     * system and the check passed.
     */
    public boolean belongsTo(UUID candidateOrganizationId) {
        return organizationId.equals(candidateOrganizationId);
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public String getUsername() {
        return username;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public String getDisplayName() {
        return displayName;
    }

    public AccountStatus getStatus() {
        return status;
    }

    public short getFailedAttempts() {
        return failedAttempts;
    }

    public Instant getLockedUntil() {
        return lockedUntil;
    }

    public Instant getLastLoginAt() {
        return lastLoginAt;
    }

    // ---------------------------------------------------------------- helpers

    /**
     * Lower-cased so {@code Rahim} and {@code rahim} cannot become two accounts. Restricted to a
     * conservative alphabet because a username reaches audit entries and log lines.
     */
    static String normalisedUsername(String username) {
        String value = Text.required(username, "username").toLowerCase(Locale.ROOT);
        if (!value.matches("^[a-z0-9][a-z0-9._-]{2,49}$")) {
            throw new IllegalArgumentException(
                    "username must be 3-50 characters of a-z, 0-9, '.', '_' or '-', "
                            + "starting alphanumeric: " + value);
        }
        return value;
    }

    /** Never includes the hash, the status detail, or anything else useful to an attacker. */
    @Override
    public String toString() {
        return "Account[" + username + "]";
    }
}
