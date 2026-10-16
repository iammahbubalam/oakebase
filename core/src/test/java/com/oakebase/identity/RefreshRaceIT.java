package com.oakebase.identity;

import com.oakebase.identity.internal.service.RefreshTokenService;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Two refreshes presenting the same token at the same moment.
 *
 * <p>This is the race that defeats reuse detection. Rotation reads the token, checks it has not
 * been spent, and then writes — three steps with no lock between them. Under {@code READ COMMITTED}
 * two callers can both pass the check before either writes, and then <strong>both</strong> receive
 * a working successor. The family is left with two live tokens, no theft signal fires, and the
 * attacker's location of the chain survives indefinitely.
 *
 * <p>It is not a theoretical window. It is exactly the situation reuse detection exists for: the
 * legitimate client and whoever stole its token both refreshing at once.
 *
 * <p>Since core plan 19f.2 it is also what two browser tabs do every fifteen minutes. The claim
 * still decides a single winner — the conditional update cannot be won twice — and the loser is
 * then judged like any retry within the grace window: same device, winner's successor unused, so
 * it gets its own successor instead of signing the user out.
 */
@DisplayName("concurrent refresh")
class RefreshRaceIT extends AbstractIntegrationTest {

    @Autowired
    private RefreshTokenService sessions;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("two simultaneous refreshes from one device: one claims, the other is a retry, both carry on")
    void oneClaimsOneRetries() throws Exception {
        UUID account = TestIdentities.account(jdbc, "racer");
        String token = sessions.issue(account, "device", "Phone", "127.0.0.1");

        AtomicInteger succeeded = new AtomicInteger();
        AtomicInteger refused = new AtomicInteger();

        // A barrier, so both threads are inside rotate() at the same instant rather than merely
        // submitted at the same time.
        CyclicBarrier startTogether = new CyclicBarrier(2);
        Callable<Void> refresh = () -> {
            startTogether.await();
            try {
                sessions.rotate(token, "device", "127.0.0.1");
                succeeded.incrementAndGet();
            } catch (RuntimeException e) {
                refused.incrementAndGet();
            }
            return null;
        };

        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<Void> a = pool.submit(refresh);
            Future<Void> b = pool.submit(refresh);
            a.get();
            b.get();
        }

        Long live = jdbc.queryForObject(
                "SELECT count(*) FROM identity.refresh_token WHERE account_id = ? "
                        + "AND revoked_at IS NULL", Long.class, account);
        Long rotated = jdbc.queryForObject(
                "SELECT count(*) FROM identity.refresh_token WHERE account_id = ? "
                        + "AND replaced_by IS NOT NULL", Long.class, account);

        assertThat(succeeded.get()).isEqualTo(2);
        assertThat(refused.get()).isZero();
        // Two live successors of one token — the retry's location and the claimer's.
        assertThat(live).isEqualTo(2);
        // But only one rotation was ever claimed: the conditional update still has one winner, which
        // is what keeps a thief's later replay (after either successor is used) detectable.
        assertThat(rotated).isEqualTo(1);
    }

    @Test
    @DisplayName("outside the grace window a replay is reuse, and the family goes")
    void replayOutsideTheWindow() throws Exception {
        UUID account = TestIdentities.account(jdbc, "strict");
        String token = sessions.issue(account, "device", "Phone", "127.0.0.1");
        sessions.rotate(token, "device", "127.0.0.1");
        // Outside the window — what every retry looked like before 19f.2.
        jdbc.update("UPDATE identity.refresh_token SET revoked_at = revoked_at - interval '1 minute' "
                + "WHERE account_id = ? AND revoked_at IS NOT NULL", account);

        assertThatThrownBy(() -> sessions.rotate(token, "device", "127.0.0.1"))
                .isInstanceOf(DomainException.class);

        Long live = jdbc.queryForObject(
                "SELECT count(*) FROM identity.refresh_token WHERE account_id = ? "
                        + "AND revoked_at IS NULL", Long.class, account);
        assertThat(live).as("a replay outside the window revokes the whole family").isZero();
    }
}
