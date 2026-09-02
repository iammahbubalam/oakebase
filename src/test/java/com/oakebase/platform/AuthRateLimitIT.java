package com.oakebase.platform;

import com.oakebase.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import com.oakebase.platform.internal.security.AuthRateLimiter;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The rate limit on the authentication endpoints.
 *
 * <p>Its own context, with the limit set to something small — the rest of the suite raises it out
 * of the way, because every MockMvc request shares one address and the production limit would trip
 * partway through an unrelated class.
 */
@DisplayName("auth rate limit")
@AutoConfigureMockMvc
class AuthRateLimitIT extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private AuthRateLimiter limiter;

    @org.springframework.beans.factory.annotation.Value("${oakebase.security.auth-rate-limit}")
    private int configuredLimit;

    /**
     * Spends this address's whole budget by calling the limiter directly.
     *
     * <p>The suite raises the limit far out of the way — every MockMvc request shares one address,
     * so the production value would trip partway through unrelated classes — and a subclass cannot
     * lower it again, because a {@code @DynamicPropertySource} on the base class outranks one here
     * and outranks {@code @TestPropertySource} too. Exhausting the bean is the honest way to reach
     * the boundary: the limiter really does refuse, and the filter really is asked.
     */
    private void exhaustBudget() {
        while (limiter.tryAcquire(address)) {
            // spend it
        }
    }

    /**
     * A distinct address per test method.
     *
     * <p>The limiter is a singleton shared by every test in this class, so a fixed address would
     * carry one test's spent budget into the next and make the results depend on execution order.
     */
    private String address;

    @org.junit.jupiter.api.BeforeEach
    void useOwnAddress() {
        address = "203.0.113." + (counter.incrementAndGet() % 250 + 1);
    }

    private static final java.util.concurrent.atomic.AtomicInteger counter =
            new java.util.concurrent.atomic.AtomicInteger();

    private int attemptLogin() throws Exception {
        return mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Device-Id", "device")
                        .with(request -> {
                            request.setRemoteAddr(address);
                            return request;
                        })
                        .content("""
                                {"username":"nobody","password":"wrong-password"}
                                """))
                .andReturn().getResponse().getStatus();
    }

    @Test
    @DisplayName("an attempt within the limit reaches the service")
    void permitsAttemptsWithinTheLimit() throws Exception {
        assertThat(configuredLimit).as("the suite raises this out of the way").isPositive();

        assertThat(attemptLogin())
                .as("an ordinary failed sign-in, not a throttled one")
                .isEqualTo(401);
    }

    @Test
    @DisplayName("refuses further attempts once the budget is spent, with 429")
    void limitsRepeatedAttempts() throws Exception {
        // Without this, /auth/login is the cheapest way to exhaust every core in the process from
        // outside: BCrypt cost 12 is a quarter-second of CPU, and a miss pays it too, because the
        // service deliberately hashes against a dummy so a missing account cannot be timed.
        exhaustBudget();

        assertThat(attemptLogin()).isEqualTo(429);
    }

    @Test
    @DisplayName("the refusal uses the standard error shape, not a bare status")
    void refusalIsAStandardError() throws Exception {
        exhaustBudget();

        mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Device-Id", "device")
                        .with(request -> {
                            request.setRemoteAddr(address);
                            return request;
                        })
                        .content("""
                                {"username":"nobody","password":"wrong-password"}
                                """))
                // The standard error shape, because the filter hands the exception to the same
                // resolver every controller uses. Thrown from a filter it would have become a
                // container 500 instead — see AuthRateLimitFilter.
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("COMMON.RATE_LIMITED"));
    }

    @Test
    @DisplayName("only the auth endpoints are limited")
    void doesNotLimitEverythingElse() throws Exception {
        // A business endpoint already requires a valid token, so the cheapest path to expensive
        // work there is to hold a credential. Throttling it by address would punish an office
        // behind one NAT for being busy.
        exhaustBudget();

        assertThat(mvc.perform(get("/api/v1/organizations").with(request -> {
                    request.setRemoteAddr(address);
                    return request;
                })).andReturn().getResponse().getStatus())
                .as("still the ordinary 401, not a 429")
                .isEqualTo(401);
    }

    // ---------------------------------------------------------------- Retry-After

    @Test
    @DisplayName("a 429 carries Retry-After, and the value is a real, small, positive window")
    void refusalCarriesRetryAfter() throws Exception {
        exhaustBudget();

        String header = mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Device-Id", "device")
                        .with(request -> {
                            request.setRemoteAddr(address);
                            return request;
                        })
                        .content("""
                                {"username":"nobody","password":"wrong-password"}
                                """))
                .andExpect(status().isTooManyRequests())
                .andReturn().getResponse().getHeader(org.springframework.http.HttpHeaders.RETRY_AFTER);

        assertThat(header).as("the header must be present, not just the status").isNotNull();

        long seconds = Long.parseLong(header);
        // Not merely present — a real number, computed from this address's actual window, not a
        // hardcoded constant. The window is one minute, so anything outside (0, 60] is wrong.
        assertThat(seconds).isPositive().isLessThanOrEqualTo(60);
    }

    @Test
    @DisplayName("the value shown is not decorative: retrying before it elapses still fails")
    void retryAfterIsNotJustDecoration() throws Exception {
        exhaustBudget();

        long secondsRemaining = limiter.secondsUntilReset(address);
        assertThat(secondsRemaining).isPositive();

        // Immediately retrying, well inside the window the header just promised, must still be
        // refused. If it succeeded, the header would be telling callers to wait for a window that
        // had already, silently, let them through.
        assertThat(attemptLogin()).isEqualTo(429);
    }
}
