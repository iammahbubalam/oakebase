package com.oakebase.identity;

import com.oakebase.identity.internal.service.RefreshTokenService;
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

/**
 * Two refreshes presenting the same token at the same moment.
 *
 * <p>This is the race that defeats reuse detection. Rotation reads the token, checks it has not
 * been spent, and then writes — three steps with no lock between them. Under {@code READ COMMITTED}
 * two callers can both pass the check before either writes, and then <strong>both</strong> receive
 * a working successor. The family is left with two live tokens, no theft signal fires, and the
 * attacker's branch of the chain survives indefinitely.
 *
 * <p>It is not a theoretical window. It is exactly the situation reuse detection exists for: the
 * legitimate client and whoever stole its token both refreshing at once.
 */
@DisplayName("concurrent refresh")
class RefreshRaceIT extends AbstractIntegrationTest {

    @Autowired
    private RefreshTokenService sessions;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("only one of two simultaneous refreshes succeeds")
    void oneWinsOneLoses() throws Exception {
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

        assertThat(succeeded.get())
                .as("two successors from one token would mean the family has two live branches, "
                        + "and a stolen token could be refreshed forever alongside the real client")
                .isEqualTo(1);
        assertThat(refused.get()).isEqualTo(1);

        // Zero, not one. The caller that loses the claim cannot tell a double-submit from a theft
        // — both look identical from here — so it applies the same rule as any other reuse and
        // revokes the family, including the winner's fresh successor.
        //
        // That is the strict reading, and it is the one plan 02 §10 chose. Its cost is real and
        // worth stating: a mobile client that retries a refresh after a dropped response is
        // signed out. The alternative is a short grace window in which a second rotation of the
        // same token returns the same successor instead of revoking — the standard remedy, and a
        // decision to take deliberately rather than discover from a support call.
        assertThat(live)
                .as("a lost rotation race is treated as reuse, so the whole family goes")
                .isZero();
    }
}
