package com.oakebase.identity.internal.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.UuidGenerator;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One refresh token: a long-lived, single-use credential bound to one device.
 *
 * <p>Thirty days is only defensible because of what this class enforces. Field staff work from
 * phones and cannot be made to sign in weekly — a seven-day refresh produces a password written on
 * a wall, which is strictly worse. Four mechanisms make the long life safe, and none is optional:
 *
 * <ul>
 *   <li><strong>The value is never stored.</strong> Only its SHA-256. A database dump must not be a
 *       set of working sessions.</li>
 *   <li><strong>Single use.</strong> Every refresh issues a new token and revokes the one
 *       presented, so any one value is live for minutes rather than thirty days.</li>
 *   <li><strong>Family revocation on reuse.</strong> An already-rotated token being presented has
 *       exactly one explanation: someone kept a copy. See {@link #isSpent()}.</li>
 *   <li><strong>Device binding.</strong> A token lifted off the device is inert elsewhere.</li>
 * </ul>
 *
 * <p>Not an {@code AuditableEntity}: it has no {@code @Version} because it is never edited
 * concurrently by two users, and its timestamps are named for what they mean here — {@code issued},
 * {@code lastUsed}, {@code revoked} — rather than {@code created} and {@code updated}.
 */
@Entity
@Table(name = "refresh_token", schema = "identity")
public class RefreshToken {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "account_id", nullable = false, updatable = false)
    private UUID accountId;

    /** SHA-256 of the token. The token itself exists only in the response that carried it. */
    @Column(name = "token_hash", nullable = false, length = 64, updatable = false)
    private String tokenHash;

    /**
     * The rotation chain. Every token descended from one login shares this, so a single reuse can
     * revoke the whole lineage rather than the one row that happened to be presented.
     */
    @Column(name = "family_id", nullable = false, updatable = false)
    private UUID familyId;

    @Column(name = "device_id_hash", nullable = false, length = 64, updatable = false)
    private String deviceIdHash;

    /**
     * Display only — it renders the session list. Derived from a User-Agent, which is
     * caller-supplied and trivially forged, so it must never take part in a decision.
     */
    @Column(name = "device_label", length = 100)
    private String deviceLabel;

    @Column(name = "ip_first_seen", length = 45, updatable = false)
    private String ipFirstSeen;

    @Column(name = "ip_last_seen", length = 45)
    private String ipLastSeen;

    /**
     * When the sign-in that began this family happened. Copied unchanged into every successor, so
     * the chain remembers its own start however many times it has rotated.
     */
    @Column(name = "family_started_at", nullable = false, updatable = false)
    private Instant familyStartedAt;

    @Column(name = "issued_at", nullable = false, updatable = false)
    private Instant issuedAt;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Column(name = "last_used_at")
    private Instant lastUsedAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    /** The token this one was rotated into. Null until it is used, and the audit trail of a chain. */
    @Column(name = "replaced_by")
    private UUID replacedBy;

    protected RefreshToken() {
    }

    private RefreshToken(UUID accountId, UUID familyId, Instant familyStartedAt, String tokenHash,
                         String deviceIdHash, String deviceLabel, String ip, Duration ttl,
                         Duration maxFamilyLifetime) {
        this.accountId = Objects.requireNonNull(accountId, "accountId");
        this.familyId = Objects.requireNonNull(familyId, "familyId");
        this.familyStartedAt = Objects.requireNonNull(familyStartedAt, "familyStartedAt");
        this.tokenHash = Objects.requireNonNull(tokenHash, "tokenHash");
        this.deviceIdHash = Objects.requireNonNull(deviceIdHash, "deviceIdHash");
        this.deviceLabel = deviceLabel;
        this.ipFirstSeen = ip;
        this.ipLastSeen = ip;
        this.issuedAt = Instant.now();

        // The whole point of family_started_at. Without the min(), each rotation would hand its
        // successor a fresh full ttl and the session would never end: refresh every fifteen
        // minutes and a thirty-day token is a permanent one.
        Instant slidingExpiry = issuedAt.plus(ttl);
        Instant absoluteExpiry = familyStartedAt.plus(maxFamilyLifetime);
        this.expiresAt = slidingExpiry.isBefore(absoluteExpiry) ? slidingExpiry : absoluteExpiry;
    }

    /* The first token of a new family — one login, one family. */
    /**
     * A brand-new session. The family starts now, so the absolute cap runs from this sign-in.
     */
    public static RefreshToken startFamily(UUID accountId, String tokenHash, String deviceIdHash,
                                           String deviceLabel, String ip, Duration ttl,
                                           Duration maxFamilyLifetime) {
        return new RefreshToken(accountId, UUID.randomUUID(), Instant.now(), tokenHash,
                deviceIdHash, deviceLabel, ip, ttl, maxFamilyLifetime);
    }

    /*
     * Builds the successor for this token: same family, same device, new value.
     *
     * <p>It does <strong>not</strong> spend the predecessor. That is done by a single conditional
     * update in the repository, which is the only way two simultaneous refreshes cannot both
     * succeed — see {@code RefreshTokenRepository.claimForRotation}. Doing it here as well would
     * be a second, unsynchronised writer of the same fact.
     */
    /**
     * The next token in this chain. Inherits the family and, critically, the family's start — so
     * its expiry is capped by when the holder actually signed in, not by when they last refreshed.
     */
    public RefreshToken successor(String newTokenHash, String ip, Duration ttl,
                                  Duration maxFamilyLifetime) {
        RefreshToken next = new RefreshToken(accountId, familyId, familyStartedAt, newTokenHash,
                deviceIdHash, deviceLabel, ipFirstSeen, ttl, maxFamilyLifetime);
        next.ipLastSeen = ip;
        return next;
    }

    /**
     * Whether this family has run past its absolute limit. Distinct from {@link #isExpired()},
     * which asks about this token: a rotation may hand back a token that is itself fresh while the
     * session it belongs to is already over.
     */
    public boolean familyLifetimeExceeded(Duration maxFamilyLifetime) {
        return !Instant.now().isBefore(familyStartedAt.plus(maxFamilyLifetime));
    }


    public void revoke() {
        if (revokedAt == null) {
            this.revokedAt = Instant.now();
        }
    }

    // ---------------------------------------------------------------- state

    /** Live: not revoked and not expired. */
    public boolean isUsable() {
        return revokedAt == null && expiresAt.isAfter(Instant.now());
    }

    /**
     * Already rotated or revoked, and therefore presented by someone who kept a copy.
     *
     * <p>Distinct from merely expired. An expired token is a client that was offline too long — a
     * normal event, answered by asking them to sign in again. A <em>spent</em> token being
     * presented has one explanation, and the whole family goes.
     */
    public boolean isSpent() {
        return revokedAt != null;
    }

    public boolean isExpired() {
        return !expiresAt.isAfter(Instant.now());
    }

    /**
     * Spent by a rotation — not by logout or a family revocation — no longer than {@code grace} ago.
     *
     * <p>The only kind of spent token {@code RefreshTokenService} may still honour: a client whose
     * refresh response was lost, or two tabs refreshing at once, presents the token it just rotated
     * a few seconds later. A zero grace makes this always false.
     */
    public boolean wasRotatedWithin(Duration grace, Instant now) {
        return replacedBy != null && revokedAt != null && revokedAt.isAfter(now.minus(grace));
    }

    /**
     * Constant-time comparison. A device id hash is not a secret, but comparing it with
     * {@code equals} makes the check's cost depend on how many leading characters match, and
     * timing oracles are cheap to avoid and tedious to discover.
     */
    public boolean isFromDevice(String candidateDeviceIdHash) {
        if (candidateDeviceIdHash == null) {
            return false;
        }
        return java.security.MessageDigest.isEqual(
                deviceIdHash.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                candidateDeviceIdHash.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    // ---------------------------------------------------------------- accessors

    public UUID getId() {
        return id;
    }

    public UUID getAccountId() {
        return accountId;
    }

    /**
     * The stored hash, used by {@code RefreshTokenService} to name this row in the conditional
     * update that claims it for rotation.
     *
     * <p>Public because that service lives in a different package. The comment here used to say
     * "package-private on purpose" directly above a {@code public} declaration — describing an
     * access control that was not in force, which is worse than none, because a reader takes it on
     * trust. What actually keeps the hash inside this module is that nothing may import
     * {@code identity} at all; the boundary test enforces that, and this accessor never leaves the
     * module because {@code SessionView} does not carry it.
     */
    public String getTokenHash() {
        return tokenHash;
    }

    public UUID getFamilyId() {
        return familyId;
    }

    public UUID getReplacedBy() {
        return replacedBy;
    }

    public String getDeviceLabel() {
        return deviceLabel;
    }

    public String getIpLastSeen() {
        return ipLastSeen;
    }

    public Instant getIssuedAt() {
        return issuedAt;
    }

    public Instant getFamilyStartedAt() {
        return familyStartedAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getLastUsedAt() {
        return lastUsedAt;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }

    /** Never the hash, never the device id, never anything that identifies the session's holder. */
    @Override
    public String toString() {
        return "RefreshToken[" + id + " family=" + familyId + (isUsable() ? " live" : " dead") + "]";
    }
}
