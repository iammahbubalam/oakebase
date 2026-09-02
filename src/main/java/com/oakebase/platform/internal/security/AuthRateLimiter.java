package com.oakebase.platform.internal.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A fixed-window attempt counter, per caller address, for the authentication endpoints.
 *
 * <p><strong>Account lockout does not cover this.</strong> Lockout protects one account from being
 * guessed; it does nothing about an attacker spraying one common password across thousands of
 * usernames, and nothing at all about load. Password hashing is BCrypt at cost 12 — roughly a
 * quarter-second of CPU per attempt, deliberately — and {@code AuthenticationService} pays that
 * cost even when the username does not exist, so that a missing account cannot be identified by a
 * stopwatch. Both properties are correct, and together they make {@code /auth/login} the cheapest
 * way to exhaust every core in this process from outside, with no credentials at all.
 *
 * <p>In memory, and that is the right size for one deployment: the state is a few thousand small
 * entries, it costs no network hop on the hot path, and it disappears on restart — which matters
 * only to an attacker who can force restarts, and one who can do that has a larger lever already.
 * A second instance would need this moved behind something shared; spec §3.4 says Redis arrives
 * when a measured need does, and this would be one.
 *
 * <p>Fixed window rather than a sliding log or token bucket. A window permits at most two bursts
 * back to back at a boundary, which is a real imprecision and an irrelevant one here: the limit
 * exists to keep the number of BCrypt hashes per minute bounded, not to be exact.
 */
@Component
public class AuthRateLimiter {

    private static final Duration WINDOW = Duration.ofMinutes(1);

    /**
     * Generous next to what a person does — a human mistypes a password three or four times, not
     * twenty — and far below what it takes to make guessing worthwhile or to occupy a core.
     *
     * <p>Configurable because the right number depends on how callers are distributed: every
     * request through one office NAT shares an address, and a limit tuned for direct clients would
     * lock that whole office out. Tune it against real traffic, not against this default.
     */
    private final int maxAttemptsPerWindow;

    /**
     * A ceiling on the map itself. Without one, an attacker rotating source addresses turns a
     * defence against exhausting the CPU into a way of exhausting the heap.
     */
    private static final int MAX_TRACKED_CLIENTS = 10_000;

    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    public AuthRateLimiter(@Value("${oakebase.security.auth-rate-limit:20}") int maxAttemptsPerWindow) {
        this.maxAttemptsPerWindow = maxAttemptsPerWindow;
    }

    /** How many callers are currently tracked. For the test that asserts memory stays bounded. */
    int trackedClients() {
        return windows.size();
    }

    /** @return true if this attempt is within the limit and may proceed */
    public boolean tryAcquire(String clientKey) {
        Instant now = Instant.now();

        if (windows.size() > MAX_TRACKED_CLIENTS) {
            prune(now);
        }

        Window window = windows.compute(clientKey, (key, existing) ->
                existing == null || existing.hasExpired(now) ? new Window(now) : existing);

        return window.count.incrementAndGet() <= maxAttemptsPerWindow;
    }

    /**
     * Drops windows that have already expired.
     *
     * <p>Called only when the map is over its ceiling, rather than on a schedule: a scheduled
     * sweep would run forever on an idle system to clean up nothing.
     */
    private void prune(Instant now) {
        windows.values().removeIf(window -> window.hasExpired(now));

        if (windows.size() > MAX_TRACKED_CLIENTS) {
            // Still over after pruning: every entry is live, which means a distributed attempt.
            // Clearing loses accounting for one window rather than growing without bound — the
            // bounded memory matters more than the precision of the count.
            windows.clear();
        }
    }

    private static final class Window {

        private final Instant startedAt;
        private final AtomicInteger count = new AtomicInteger();

        private Window(Instant startedAt) {
            this.startedAt = startedAt;
        }

        private boolean hasExpired(Instant now) {
            return startedAt.plus(WINDOW).isBefore(now);
        }
    }
}
