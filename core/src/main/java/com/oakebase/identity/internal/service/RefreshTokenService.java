package com.oakebase.identity.internal.service;

import com.oakebase.identity.internal.domain.RefreshToken;
import com.oakebase.identity.internal.error.IdentityError;
import com.oakebase.identity.internal.persistence.RefreshTokenRepository;
import com.oakebase.identity.internal.security.TokenHashing;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Issuing, rotating and revoking refresh tokens.
 *
 * <p>The two branches worth reading are in {@link #rotate}: <strong>reuse detection</strong> and
 * <strong>device mismatch</strong>. Both revoke the entire family rather than the token presented,
 * because both mean the same thing — a copy of this session exists somewhere it should not — and
 * revoking only the presented token would leave the thief's copy working.
 */
@Service
public class RefreshTokenService {

    private static final Logger log = LoggerFactory.getLogger(RefreshTokenService.class);

    private final RefreshTokenRepository tokens;
    private final SessionRevocations revocations;
    private final AuditLog audit;
    private final Duration ttl;

    /**
     * The absolute end of a session, counted from the sign-in that began it. {@link #ttl} alone
     * bounds nothing, because rotation hands each successor a fresh full window.
     */
    private final Duration maxFamilyLifetime;

    /**
     * How long a token just rotated may be presented again without reading as theft — see
     * {@link #retryWithinGrace}. Zero restores the strict rule: any second presentation revokes.
     */
    private final Duration reuseGrace;

    RefreshTokenService(RefreshTokenRepository tokens, SessionRevocations revocations,
                        AuditLog audit,
                        @Value("${oakebase.security.jwt.refresh-ttl}") Duration ttl,
                        @Value("${oakebase.security.jwt.session-max-lifetime}")
                        Duration maxFamilyLifetime,
                        @Value("${oakebase.security.jwt.refresh-reuse-grace}") Duration reuseGrace) {
        this.tokens = tokens;
        this.revocations = revocations;
        this.audit = audit;
        this.ttl = ttl;
        this.maxFamilyLifetime = maxFamilyLifetime;
        this.reuseGrace = reuseGrace;
    }

    /**
     * Starts a new family. One login, one family, one device.
     *
     * @return the raw token, which the caller returns to the client. It is not stored anywhere and
     *         cannot be recovered afterwards — only its hash exists on the row.
     */
    @Transactional
    public String issue(UUID accountId, String deviceId, String deviceLabel, String ip) {
        return startSession(accountId, deviceId, deviceLabel, ip).refreshToken();
    }

    /** As {@link #issue}, also naming the new session so the access token can carry it. */
    @Transactional
    public Issued startSession(UUID accountId, String deviceId, String deviceLabel, String ip) {
        // Required. A refresh token bound to nothing is not bound, and letting a null through would
        // produce a row whose device hash is the hash of the string "null" — which every other
        // caller passing null would then match.
        Objects.requireNonNull(accountId, "accountId");
        if (deviceId == null || deviceId.isBlank()) {
            throw new DomainException(IdentityError.DEVICE_ID_REQUIRED,
                    "A device id is required to issue a refresh token.");
        }

        String raw = TokenHashing.newToken();

        RefreshToken first = tokens.save(RefreshToken.startFamily(accountId, TokenHashing.sha256(raw),
                TokenHashing.sha256(deviceId), deviceLabel, ip, ttl, maxFamilyLifetime));

        return new Issued(raw, first.getFamilyId());
    }

    /**
     * Exchanges a refresh token for its successor.
     *
     * @return the account the session belongs to, and the new raw token
     * @throws DomainException {@code IDENTITY.INVALID_SESSION} for every failure alike — unknown,
     *         expired, already spent, or from the wrong device. The caller is told to sign in
     *         again and nothing more; which of the four it was would tell an attacker holding a
     *         stolen token whether the token was real.
     */
    @Transactional
    public Rotation rotate(String presentedToken, String deviceId, String ip) {
        // Guarded here rather than only in the caller. This is a public method on a public service,
        // and an invariant enforced one class away is one the next caller will not know about —
        // a null would otherwise reach TokenHashing and surface as a 500 rather than a 401.
        //
        // The same answer as every other rotation failure: telling a caller that their token was
        // "missing" rather than "invalid" is still telling them something.
        if (presentedToken == null || presentedToken.isBlank()
                || deviceId == null || deviceId.isBlank()) {
            throw invalidSession();
        }

        RefreshToken token = tokens.findByTokenHash(TokenHashing.sha256(presentedToken))
                .orElseThrow(() -> {
                    // No row at all. Either invented, or from a family already deleted.
                    log.info("refresh rejected: no such token");
                    return invalidSession();
                });

        // Reuse detection. A spent token is one that was already rotated or revoked, and a client
        // that follows the protocol never presents one — it discarded it the moment it received a
        // successor. The only way this happens is that a copy was kept, so the whole lineage goes:
        // revoking just this row would leave the thief's copy of the *successor* working.
        if (token.isSpent()) {
            // Unless it is the client itself retrying seconds later — see retryWithinGrace.
            RefreshToken retried = retryWithinGrace(token, deviceId);
            if (retried != null) {
                return branch(retried, ip);
            }
            // Committed in its own transaction, precisely so it survives the exception below.
            int revoked = revocations.revokeFamily(token.getFamilyId());
            log.warn("refresh token reuse detected for account {} — revoked {} tokens in family {}",
                    token.getAccountId(), revoked, token.getFamilyId());
            // The single most important entry this system writes: it is the only record that a
            // session was stolen. Neither the token nor its hash appears — the family id is enough
            // to correlate, and is useless to anyone who obtains the log.
            audit.record("IDENTITY.REFRESH_TOKEN_REUSED", "ACCOUNT", token.getAccountId(),
                    java.util.Map.of("familyId", token.getFamilyId().toString(),
                            "tokensRevoked", revoked));
            throw invalidSession();
        }

        // Device mismatch. Same reasoning: a legitimate client refreshes from the device that
        // logged in. A different device holding this family's token means the token travelled.
        if (!token.isFromDevice(TokenHashing.sha256(deviceId))) {
            int revoked = revocations.revokeFamily(token.getFamilyId());
            log.warn("refresh token presented from a different device for account {} — "
                    + "revoked {} tokens in family {}",
                    token.getAccountId(), revoked, token.getFamilyId());
            audit.record("IDENTITY.REFRESH_DEVICE_MISMATCH", "ACCOUNT", token.getAccountId(),
                    java.util.Map.of("familyId", token.getFamilyId().toString(),
                            "tokensRevoked", revoked));
            throw invalidSession();
        }

        // Expiry is the ordinary case — a client that was offline for a month. It revokes nothing
        // beyond itself, because nothing suspicious happened.
        if (token.isExpired()) {
            log.info("refresh rejected: expired");
            throw invalidSession();
        }

        // The session's own end, as opposed to this token's. Checked separately because a token
        // minted minutes ago can belong to a chain that started ninety days back, and refusing
        // only on the token's expiry is what let a session renew itself indefinitely. The whole
        // family goes, so the holder signs in again rather than discovering one dead token.
        if (token.familyLifetimeExceeded(maxFamilyLifetime)) {
            int revoked = revocations.revokeFamily(token.getFamilyId());
            log.info("refresh rejected: session for account {} reached its maximum lifetime — "
                    + "revoked {} tokens in family {}",
                    token.getAccountId(), revoked, token.getFamilyId());
            audit.record("IDENTITY.SESSION_LIFETIME_REACHED", "ACCOUNT", token.getAccountId(),
                    java.util.Map.of("familyId", token.getFamilyId().toString(),
                            "startedAt", token.getFamilyStartedAt().toString(),
                            "tokensRevoked", revoked));
            throw invalidSession();
        }

        // The authoritative check. Everything above reads a snapshot; this is the one step that
        // cannot be won twice. A caller that loses here presented a token another request had
        // already spent between our read and now — which is a reuse, and is treated as one.
        if (tokens.claimForRotation(token.getTokenHash(), Instant.now()) == 0) {
            // The winner has committed by now — the conditional update waited for its row lock —
            // so the token re-read here names the successor it was rotated into. Two tabs of the
            // same browser refreshing at once land here, and are a retry, not a theft.
            RefreshToken current = tokens.findByTokenHash(token.getTokenHash()).orElse(token);
            RefreshToken retried = retryWithinGrace(current, deviceId);
            if (retried != null) {
                return branch(retried, ip);
            }
            int revoked = revocations.revokeFamily(token.getFamilyId());
            log.warn("lost the rotation race for account {} — treating as reuse, "
                    + "revoked {} tokens in family {}",
                    token.getAccountId(), revoked, token.getFamilyId());
            audit.record("IDENTITY.REFRESH_TOKEN_REUSED", "ACCOUNT", token.getAccountId(),
                    java.util.Map.of("familyId", token.getFamilyId().toString(),
                            "tokensRevoked", revoked, "cause", "CONCURRENT_ROTATION"));
            throw invalidSession();
        }

        String raw = TokenHashing.newToken();
        RefreshToken successor = tokens.save(
                token.successor(TokenHashing.sha256(raw), ip, ttl, maxFamilyLifetime));
        tokens.linkReplacement(token.getId(), successor.getId());

        return new Rotation(token.getAccountId(), raw, token.getFamilyId());
    }

    /**
     * The one kind of spent token still honoured: rotated (not revoked) within {@link #reuseGrace},
     * presented from the same device, and whose successor is <strong>still unused and live</strong>.
     *
     * <p>That last condition is what keeps reuse detection intact. A response lost on a mobile
     * network, or two browser tabs refreshing together, re-present the token before anyone has used
     * its successor — nobody holds the successor, or the other tab is about to. A thief replaying a
     * copied token after the real client has moved on finds the successor already spent, and the
     * family is revoked exactly as before. So is any presentation after logout, which revokes the
     * successor too. This is the refresh-token "reuse interval" of Auth0 and the rotation grace
     * period of Okta (30 seconds there too), with the successor check added.
     *
     * @return the token to branch from, or {@code null} when the strict rule applies
     */
    private @Nullable RefreshToken retryWithinGrace(RefreshToken token, String deviceId) {
        Instant now = Instant.now();
        if (!token.wasRotatedWithin(reuseGrace, now) || !token.isFromDevice(TokenHashing.sha256(deviceId))
                || token.familyLifetimeExceeded(maxFamilyLifetime)) {
            return null;
        }
        boolean successorUnused = tokens.findById(token.getReplacedBy())
                .filter(successor -> successor.isUsable())
                .isPresent();
        return successorUnused ? token : null;
    }

    /**
     * A second successor of a token already rotated — the family briefly has two live branches, one
     * per retry, each single-use from here on. Audited, so a retry that was in fact a theft is still
     * on record against the family.
     */
    private Rotation branch(RefreshToken token, String ip) {
        String raw = TokenHashing.newToken();
        tokens.save(token.successor(TokenHashing.sha256(raw), ip, ttl, maxFamilyLifetime));
        log.info("refresh retried within the grace window for account {} in family {}",
                token.getAccountId(), token.getFamilyId());
        audit.record("IDENTITY.REFRESH_RETRY_ACCEPTED", "ACCOUNT", token.getAccountId(),
                java.util.Map.of("familyId", token.getFamilyId().toString()));
        return new Rotation(token.getAccountId(), raw, token.getFamilyId());
    }

    /** Ends one session — an ordinary logout. */
    @Transactional
    public void revoke(String presentedToken) {
        // Silent when the token is unknown, missing or blank: logging out is idempotent, and a
        // client retrying after a dropped response must not be handed an error for succeeding
        // twice. A blank token is simply nothing to revoke, not a failure to report.
        if (presentedToken == null || presentedToken.isBlank()) {
            return;
        }
        // Optional.ifPresent never passes null; the guard that used to be here read as a real
        // check and could not fire. Using a lambda keeps the token parameter explicitly non-null
        // for nullness analysis while preserving the same idempotent revoke behavior.
        tokens.findByTokenHash(TokenHashing.sha256(presentedToken)).ifPresent(token -> token.revoke());
    }

    /**
     * Ends one named session — "sign out my lost phone".
     *
     * @return whether a session was ended. Scoped by account id in the query, so one user cannot
     *         end another's session by guessing an id.
     */
    @Transactional
    public boolean revokeSession(UUID accountId, UUID sessionId) {
        if (accountId == null || sessionId == null) {
            return false;
        }
        return tokens.findByIdAndAccountId(sessionId, accountId)
                .filter(token -> token != null && token.isUsable())
                .map(token -> {
                    token.revoke();
                    return true;
                })
                .orElse(false);
    }

    /**
     * Ends every session for an account.
     *
     * <p>Called on password change and by an administrator revoking a lost device. This is the
     * mechanism that makes a thirty-day refresh defensible: without it, a stolen phone is thirty
     * days of access with nothing anyone can do about it.
     */
    public int revokeAllSessions(UUID accountId) {
        // Its own transaction too: callers on the refresh path reject the request afterwards.
        int revoked = revocations.revokeAllForAccount(accountId);
        log.info("revoked {} sessions for account {}", revoked, accountId);
        return revoked;
    }

    @Transactional(readOnly = true)
    public List<RefreshToken> liveSessions(UUID accountId) {
        return tokens.findLiveSessions(accountId, Instant.now());
    }

    private static DomainException invalidSession() {
        return new DomainException(IdentityError.INVALID_SESSION,
                "This session is no longer valid. Sign in again.");
    }

    /** @param refreshToken raw, returned to the client once and never stored */
    public record Rotation(UUID accountId, String refreshToken, UUID sessionId) {
    }

    /** @param refreshToken raw, returned once; @param sessionId the new session's (family) id */
    public record Issued(String refreshToken, UUID sessionId) {
    }
}
