package com.oakebase.identity.internal.service;

import com.oakebase.identity.internal.domain.RefreshToken;
import com.oakebase.identity.internal.error.IdentityError;
import com.oakebase.identity.internal.persistence.RefreshTokenRepository;
import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.error.DomainException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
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

    RefreshTokenService(RefreshTokenRepository tokens, SessionRevocations revocations,
                        AuditLog audit,
                        @Value("${oakebase.security.jwt.refresh-ttl}") Duration ttl) {
        this.tokens = tokens;
        this.revocations = revocations;
        this.audit = audit;
        this.ttl = ttl;
    }

    /**
     * Starts a new family. One login, one family, one device.
     *
     * @return the raw token, which the caller returns to the client. It is not stored anywhere and
     *         cannot be recovered afterwards — only its hash exists on the row.
     */
    @Transactional
    public String issue(UUID accountId, String deviceId, String deviceLabel, String ip) {
        String raw = TokenHashing.newToken();

        tokens.save(RefreshToken.startFamily(accountId, TokenHashing.sha256(raw),
                TokenHashing.sha256(deviceId), deviceLabel, ip, ttl));

        return raw;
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

        String raw = TokenHashing.newToken();
        RefreshToken successor = token.rotate(TokenHashing.sha256(raw), ip, ttl);

        tokens.save(successor);
        token.replacedBy(successor);
        tokens.save(token);

        return new Rotation(token.getAccountId(), raw);
    }

    /** Ends one session — an ordinary logout. */
    @Transactional
    public void revoke(String presentedToken) {
        // Silent when the token is unknown: logging out is idempotent, and a client retrying after
        // a dropped response must not be handed an error for succeeding twice.
        tokens.findByTokenHash(TokenHashing.sha256(presentedToken))
                .ifPresent(RefreshToken::revoke);
    }

    /**
     * Ends one named session — "sign out my lost phone".
     *
     * @return whether a session was ended. Scoped by account id in the query, so one user cannot
     *         end another's session by guessing an id.
     */
    @Transactional
    public boolean revokeSession(UUID accountId, UUID sessionId) {
        return tokens.findByIdAndAccountId(sessionId, accountId)
                .filter(RefreshToken::isUsable)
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
    public record Rotation(UUID accountId, String refreshToken) {
    }
}
