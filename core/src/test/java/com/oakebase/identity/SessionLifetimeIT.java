package com.oakebase.identity;

import com.oakebase.identity.internal.error.IdentityError;
import com.oakebase.identity.internal.service.RefreshTokenService;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A session has an end, and refreshing does not move it.
 *
 * <p>Rotation used to hand every successor a fresh {@code refresh-ttl} counted from the moment it
 * was minted. The access token expires every fifteen minutes, so a client that stays open refreshes
 * indefinitely and the thirty-day token becomes a permanent one. Device binding, single use and
 * family revocation — the four properties {@code V4} cites to justify a thirty-day token — all
 * hold throughout; none of them bounds duration. A token lifted from a device the thief also
 * controls stayed live for as long as they kept using it.
 *
 * <p>{@code family_started_at} carries the original sign-in down the chain, and each successor's
 * expiry is capped at that instant plus {@code session-max-lifetime}.
 */
@DisplayName("session lifetime")
class SessionLifetimeIT extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private RefreshTokenService sessions;

    private UUID account() {
        return TestIdentities.account(jdbc, "session");
    }

    /** Backdates the whole family, standing in for time passing. */
    private void familyStartedDaysAgo(UUID accountId, int days) {
        jdbc.update("""
                UPDATE identity.refresh_token
                SET family_started_at = now() - make_interval(days => ?)
                WHERE account_id = ?
                """, days, accountId);
    }

    // ---------------------------------------------------------------- the cap

    @Test
    @DisplayName("a session past its maximum lifetime cannot be refreshed, however fresh the token")
    void aSessionPastItsLimitIsRefused() {
        UUID accountId = account();
        String token = sessions.issue(accountId, "device-1", "Phone", "10.0.0.1");

        // The token itself is minutes old and perfectly valid. Only the chain is old — which is
        // exactly the state the old code could not distinguish, and the one an attacker reaches by
        // simply continuing to refresh.
        familyStartedDaysAgo(accountId, 91);

        assertThatThrownBy(() -> sessions.rotate(token, "device-1", "10.0.0.1"))
                .isInstanceOf(DomainException.class)
                .extracting(thrown -> ((DomainException) thrown).errorCode())
                .isEqualTo(IdentityError.INVALID_SESSION);
    }

    @Test
    @DisplayName("reaching the limit ends the whole family, not just the token presented")
    void reachingTheLimitEndsEverySessionInTheFamily() {
        UUID accountId = account();
        String token = sessions.issue(accountId, "device-1", "Phone", "10.0.0.1");
        familyStartedDaysAgo(accountId, 91);

        assertThatThrownBy(() -> sessions.rotate(token, "device-1", "10.0.0.1"))
                .isInstanceOf(DomainException.class);

        // Otherwise the holder discovers one dead token, retries, and finds another live one.
        assertThat(liveTokens(accountId))
                .as("every token in the family must be revoked")
                .isZero();
    }

    @Test
    @DisplayName("a rotated token never expires later than its family is allowed to live")
    void rotationCannotExtendTheSessionBeyondTheCap() {
        UUID accountId = account();
        String token = sessions.issue(accountId, "device-1", "Phone", "10.0.0.1");

        // 80 days in: within the 90-day cap, so the refresh succeeds — but the successor may only
        // live the remaining 10 days, not another full 30. This is the assertion that fails if
        // successor() ever goes back to `issuedAt.plus(ttl)`.
        familyStartedDaysAgo(accountId, 80);

        String rotated = sessions.rotate(token, "device-1", "10.0.0.1").refreshToken();
        assertThat(rotated).isNotEqualTo(token);

        // The live one. The predecessor is still in the table, revoked, still carrying the
        // expiry it was given at sign-in — reading max() across both measures the wrong token.
        Instant successorExpiry = jdbc.queryForObject("""
                SELECT expires_at FROM identity.refresh_token
                WHERE account_id = ? AND revoked_at IS NULL
                """, Instant.class, accountId);

        assertThat(successorExpiry)
                .as("the successor must expire within the family's remaining lifetime, "
                        + "not a fresh full refresh-ttl from now")
                .isBefore(Instant.now().plus(Duration.ofDays(11)));
    }

    // ---------------------------------------------------------------- positive controls

    @Test
    @DisplayName("a session inside its lifetime refreshes normally")
    void aYoungSessionStillRefreshes() {
        UUID accountId = account();
        String token = sessions.issue(accountId, "device-1", "Phone", "10.0.0.1");
        familyStartedDaysAgo(accountId, 5);

        // Without this, every test above would also pass against an implementation that refused
        // every refresh.
        assertThatCode(() -> sessions.rotate(token, "device-1", "10.0.0.1"))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("a new session records when it started")
    void issuingStampsTheFamilyStart() {
        UUID accountId = account();
        sessions.issue(accountId, "device-1", "Phone", "10.0.0.1");

        Instant startedAt = jdbc.queryForObject("""
                SELECT family_started_at FROM identity.refresh_token WHERE account_id = ?
                """, Instant.class, accountId);

        assertThat(startedAt)
                .isAfter(Instant.now().minus(Duration.ofMinutes(1)))
                .isBeforeOrEqualTo(Instant.now());
    }

    private int liveTokens(UUID accountId) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM identity.refresh_token
                WHERE account_id = ? AND revoked_at IS NULL
                """, Integer.class, accountId);
    }
}
