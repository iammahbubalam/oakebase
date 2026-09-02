package com.oakebase.identity.internal.service;

import com.oakebase.identity.internal.persistence.RefreshTokenRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;

/**
 * Clears out refresh tokens that can no longer authenticate anything.
 *
 * <p>{@code identity.refresh_token} had nothing deleting from it. Every sign-in writes a row and
 * every rotation writes another, so it grows with <em>traffic</em> rather than with headcount —
 * for staff working from phones all day that is thousands of rows a week, kept for ever. The
 * queries stay fast (the hot lookups are on unique or partial indexes), so this shows up as disk
 * and backup size rather than as latency, which is why it can run unnoticed for a long time.
 *
 * <p>A token is only removed once it is <strong>both</strong> dead and old. Deleting a revoked
 * token the moment it dies would be wrong: a revoked row is the evidence reuse detection points
 * at when explaining how a session was stolen, and an investigation happens days later, not
 * seconds later.
 *
 * <p>Scheduled rather than done on the request path. Pruning during a refresh would put a variable
 * DELETE in front of a user waiting to be signed in, for a problem that is not urgent.
 */
@Service
class SessionPruner {

    private static final Logger log = LoggerFactory.getLogger(SessionPruner.class);

    private final RefreshTokenRepository tokens;
    private final Duration retention;

    SessionPruner(RefreshTokenRepository tokens,
                  @Value("${oakebase.security.session-retention:P30D}") Duration retention) {
        this.tokens = tokens;
        this.retention = retention;
    }

    /**
     * Hourly. Frequent enough that a batch is small, rare enough to be invisible; the exact cadence
     * does not matter because the work is bounded by how many tokens died since the last run.
     */
    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT5M")
    @Transactional
    public void prune() {
        Instant now = Instant.now();
        int removed = tokens.deleteDeadTokens(now, now.minus(retention));

        if (removed > 0) {
            log.info("pruned {} refresh tokens that were dead and older than {}", removed, retention);
        }
    }
}
