package com.oakebase.platform.internal.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The limiter's own arithmetic, without Spring.
 *
 * <p>In the production package because the constructor is package-private — the limit is a
 * deployment decision, not something a caller chooses per call site.
 */
@DisplayName("auth rate limiter")
class AuthRateLimiterTest {

    private static final String CLIENT = "203.0.113.7";

    @Test
    @DisplayName("permits attempts up to the limit and refuses the next")
    void permitsUpToTheLimit() {
        AuthRateLimiter limiter = new AuthRateLimiter(3);

        assertThat(limiter.tryAcquire(CLIENT)).isTrue();
        assertThat(limiter.tryAcquire(CLIENT)).isTrue();
        assertThat(limiter.tryAcquire(CLIENT)).isTrue();
        assertThat(limiter.tryAcquire(CLIENT)).isFalse();
    }

    @Test
    @DisplayName("counts each caller separately")
    void countsPerClient() {
        // One address exhausting its budget must not lock out everyone else — which is what a
        // single global counter would do, turning the defence into the outage.
        AuthRateLimiter limiter = new AuthRateLimiter(2);

        limiter.tryAcquire(CLIENT);
        limiter.tryAcquire(CLIENT);
        assertThat(limiter.tryAcquire(CLIENT)).isFalse();

        assertThat(limiter.tryAcquire("198.51.100.4")).isTrue();
    }

    @Test
    @DisplayName("stays bounded when an attacker rotates addresses")
    void staysBounded() {
        // Without a ceiling on the map, a defence against exhausting the CPU becomes a way of
        // exhausting the heap: one entry per source address, retained for a minute.
        AuthRateLimiter limiter = new AuthRateLimiter(1);

        IntStream.range(0, 40_000).forEach(i -> limiter.tryAcquire("10.0." + (i / 256) + "." + (i % 256)));

        assertThat(limiter.trackedClients())
                .as("the tracking map must not grow without bound")
                .isLessThanOrEqualTo(10_000);
    }

    @Test
    @DisplayName("a refused caller is still refused on the next attempt")
    void staysRefused() {
        AuthRateLimiter limiter = new AuthRateLimiter(1);

        limiter.tryAcquire(CLIENT);

        assertThat(limiter.tryAcquire(CLIENT)).isFalse();
        assertThat(limiter.tryAcquire(CLIENT)).isFalse();
    }

    @Test
    @DisplayName("a null or unknown address is still counted, not waved through")
    void countsUnknownAddress() {
        // getRemoteAddr() can be null; the filter maps that to a single "unknown" bucket rather
        // than skipping the check, which would be a documented way around the limit.
        AuthRateLimiter limiter = new AuthRateLimiter(1);

        assertThat(limiter.tryAcquire("unknown")).isTrue();
        assertThat(limiter.tryAcquire("unknown")).isFalse();
    }
}
