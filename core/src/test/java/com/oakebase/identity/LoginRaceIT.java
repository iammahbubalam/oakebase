package com.oakebase.identity;

import com.oakebase.identity.internal.service.AuthenticationService;
import com.oakebase.identity.internal.service.command.LoginCommand;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.security.PasswordHasher;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.UniqueCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Failed sign-ins arriving at the same instant.
 *
 * <p>{@code Account} carries {@code @Version}, and recording a failure is a load-modify-save. Two
 * simultaneous wrong passwords therefore collide on the optimistic lock — and if that collision
 * escapes, the caller is told the request conflicted rather than that the password was wrong, which
 * is both a different status code and a different <em>answer</em> to "does this account exist".
 * The attempt would also not be counted, so an attacker who simply sends attempts in parallel
 * never trips the lockout at all.
 */
@DisplayName("concurrent failed logins")
class LoginRaceIT extends AbstractIntegrationTest {

    private static final String PASSWORD = "correct-horse";
    private static final int PARALLEL = 6;

    @Autowired
    private AuthenticationService authentication;

    @Autowired
    private PasswordHasher passwords;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("every parallel failure answers INVALID_CREDENTIALS and is counted")
    void parallelFailuresAreCountedAndUniform() throws Exception {
        String username = UniqueCode.username("race");
        jdbc.update("""
                INSERT INTO identity.account
                    (organization_id, username, password_hash, display_name)
                VALUES ('01900000-0000-7000-8000-000000000001', ?, ?, 'Racer')
                """, username, passwords.hash(PASSWORD));

        AtomicInteger invalidCredentials = new AtomicInteger();
        AtomicReference<String> otherFailure = new AtomicReference<>();

        CyclicBarrier startTogether = new CyclicBarrier(PARALLEL);
        Callable<Void> attempt = () -> {
            startTogether.await();
            try {
                authentication.login(new LoginCommand(username, "wrong-password",
                        "device", "Phone", "127.0.0.1"));
            } catch (DomainException e) {
                if ("IDENTITY.INVALID_CREDENTIALS".equals(e.errorCode().code())) {
                    invalidCredentials.incrementAndGet();
                } else {
                    otherFailure.compareAndSet(null, e.errorCode().code());
                }
            } catch (RuntimeException e) {
                otherFailure.compareAndSet(null, e.getClass().getSimpleName());
            }
            return null;
        };

        try (ExecutorService pool = Executors.newFixedThreadPool(PARALLEL)) {
            List<Future<Void>> running = pool.invokeAll(
                    java.util.Collections.nCopies(PARALLEL, attempt));
            for (Future<Void> f : running) {
                f.get();
            }
        }

        assertThat(otherFailure.get())
                .as("a lock collision must not surface as a different error than a wrong password")
                .isNull();
        assertThat(invalidCredentials.get()).isEqualTo(PARALLEL);

        Short attempts = jdbc.queryForObject(
                "SELECT failed_attempts FROM identity.account WHERE username = ?",
                Short.class, username);
        String status = jdbc.queryForObject(
                "SELECT status FROM identity.account WHERE username = ?", String.class, username);

        // Six wrong passwords is past the threshold of five however they arrived. An attacker who
        // simply sends them in parallel must not escape the lockout.
        assertThat(status)
                .as("attempts=%s — parallel failures must still lock the account", attempts)
                .isEqualTo("LOCKED");
    }
}
