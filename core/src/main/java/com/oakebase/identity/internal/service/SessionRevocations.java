package com.oakebase.identity.internal.service;

import com.oakebase.identity.internal.persistence.RefreshTokenRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Revocations that must survive the rejection that triggered them.
 *
 * <p><strong>{@code REQUIRES_NEW}, and a separate bean, for a reason that is invisible in a log
 * file.</strong> Every caller of these methods rejects the request immediately afterwards by
 * throwing. Inside the caller's transaction that exception rolls the revocation back with
 * everything else — so reuse detection would write "revoked 3 tokens in family X", refuse the
 * request, and then quietly undo the revocation. The thief's copy of the session would keep
 * working, the log would say it had been dealt with, and only a test that reads the rows afterwards
 * could tell the difference. This suspends the caller's transaction and commits on its own.
 *
 * <p>It cannot be a method on {@link RefreshTokenService}: Spring's proxy does not intercept a call
 * an object makes to itself, so {@code REQUIRES_NEW} there would be ignored and the revocation
 * would join the doomed transaction after all. Crossing a bean boundary is what makes it apply.
 */
@Service
class SessionRevocations {

    private final RefreshTokenRepository tokens;

    SessionRevocations(RefreshTokenRepository tokens) {
        this.tokens = tokens;
    }

    /** Every token descended from one login. Used on reuse and on device mismatch. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    int revokeFamily(UUID familyId) {
        return tokens.revokeFamily(familyId, Instant.now());
    }

    /** Every session an account has. Used when the account may no longer act. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    int revokeAllForAccount(UUID accountId) {
        return tokens.revokeAllForAccount(accountId, Instant.now());
    }
}
