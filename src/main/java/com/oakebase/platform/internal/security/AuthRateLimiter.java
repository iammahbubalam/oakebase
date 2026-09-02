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

    /**
     * How long until this caller's window clears, for the {@code Retry-After} header on the 429
     * this caller is about to receive. Rounded up: a client that retries a second early just gets
     * refused again, but a client told to wait one second less than it needed to is the annoying
     * case, not the safe one.
     *
     * <p>Called only immediately after {@link #tryAcquire} has refused the same key, so the window
     * is expected to exist. The fallback exists for correctness under a theoretical race — another
     * thread's {@code compute} finishing between the two calls — not because it is expected to fire.
     */
    public long secondsUntilReset(String clientKey) {
        Window window = windows.get(clientKey);
        if (window == null) {
            return WINDOW.toSeconds();
        }
        long remainingMillis = Duration.between(Instant.now(), window.startedAt.plus(WINDOW)).toMillis();
        return Math.max(1, (remainingMillis + 999) / 1000);
    }

    /** @return true if this attempt is within the limit and may proceed */
    public boolean tryAcquire(String clientKey) {
        Instant now = Instant.now();

        if (windows.size() >= MAX_TRACKED_CLIENTS) {
            prune(now);
        }

        // Full of live windows: refuse anything not already tracked.
        //
        // This replaces a windows.clear(). Clearing bounded the memory and lost the accounting,
        // and the comment below it called that an acceptable trade — but it is the wrong trade on
        // this particular map. The entries are attacker-influenced: whoever can reach
        // /api/v1/auth/** from more than MAX_TRACKED_CLIENTS addresses decides when the map
        // overflows, so clear() was a reset button an attacker could press, after which every
        // counter in the system was zero and password spraying ran unimpeded. The safety valve
        // handed out exactly what the limiter exists to withhold.
        //
        // Refusing a new key keeps the bound without ever discarding a count. It errs toward
        // rejection, which on an authentication endpoint under a flood is the correct direction,
        // and no window outlives a minute so the condition clears on its own.
        if (windows.size() >= MAX_TRACKED_CLIENTS && !windows.containsKey(clientKey)) {
            return false;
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
        // Expired windows only. A live count is never dropped — if pruning does not get the map
        // back under its ceiling, tryAcquire refuses new keys instead. See the note there.
        windows.values().removeIf(window -> window.hasExpired(now));
    }

    private static final class Window {

        private final Instant startedAt;
        private final AtomicInteger count = new AtomicInteger();

        private Window(Instant startedAt) {
            this.startedAt = startedAt;
        }

        private boolean hasExpired(Instant now) {
            // !isAfter rather than isBefore: a window exactly one minute old is finished, not
            // still running. One tick, but it is the difference between a bound and an off-by-one.
            return !startedAt.plus(WINDOW).isAfter(now);
        }
    }
}
