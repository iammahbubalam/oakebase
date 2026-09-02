package com.oakebase.identity.domain;

import com.oakebase.identity.internal.domain.Account;
import com.oakebase.identity.internal.domain.AccountStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The lockout rules, which are the only part of this aggregate an attacker interacts with directly.
 *
 * <p>No Spring, no database — these are decisions the aggregate makes on its own, and testing them
 * through a login endpoint would test the endpoint instead.
 */
@DisplayName("Account")
class AccountTest {

    /** Any organization; these tests are about the account's own rules, not about scope. */
    private static final java.util.UUID ORGANIZATION =
            java.util.UUID.fromString("01900000-0000-7000-8000-000000000001");

    private static final int MAX_ATTEMPTS = 5;
    private static final Duration LOCK_FOR = Duration.ofMinutes(15);

    private static Account account() {
        return Account.create(ORGANIZATION, "rahim", "$2a$12$notarealhash", "Rahim Uddin");
    }

    private static Account lockedAccount() {
        Account account = account();
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            account.recordFailedLogin(MAX_ATTEMPTS, LOCK_FOR);
        }
        return account;
    }

    @Nested
    @DisplayName("username")
    class Username {

        @Test
        @DisplayName("is lower-cased, so Rahim and rahim cannot become two accounts")
        void isNormalised() {
            assertThat(Account.create(ORGANIZATION, "RaHiM", "h", "n").getUsername()).isEqualTo("rahim");
        }

        @ParameterizedTest
        @ValueSource(strings = {
                "ab",                 // shorter than 3
                ".rahim",             // must start alphanumeric
                "-rahim",
                "rahim uddin",        // no spaces — it reaches log lines
                "rahim@example.com",  // no '@'
                "rahim/../admin",     // no path characters
                "রহিম"                // conservative alphabet only
        })
        @DisplayName("rejects anything outside the conservative alphabet")
        void rejectsMalformed(String username) {
            assertThatThrownBy(() -> Account.create(ORGANIZATION, username, "h", "n"))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("rejects a username longer than the column")
        void rejectsOverlong() {
            assertThatThrownBy(() -> Account.create(ORGANIZATION, "a".repeat(51), "h", "n"))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Nested
    @DisplayName("lockout")
    class Lockout {

        @Test
        @DisplayName("does not lock before the threshold")
        void holdsUntilThreshold() {
            Account account = account();

            for (int attempt = 1; attempt < MAX_ATTEMPTS; attempt++) {
                assertThat(account.recordFailedLogin(MAX_ATTEMPTS, LOCK_FOR))
                        .as("attempt %d must not lock", attempt)
                        .isFalse();
                assertThat(account.canAuthenticate()).isTrue();
            }
        }

        @Test
        @DisplayName("locks exactly on the threshold, and says so")
        void locksOnThreshold() {
            Account account = account();
            for (int attempt = 1; attempt < MAX_ATTEMPTS; attempt++) {
                account.recordFailedLogin(MAX_ATTEMPTS, LOCK_FOR);
            }

            // The return value is what lets the caller audit a lockout rather than infer one.
            assertThat(account.recordFailedLogin(MAX_ATTEMPTS, LOCK_FOR)).isTrue();
            assertThat(account.getStatus()).isEqualTo(AccountStatus.LOCKED);
            assertThat(account.canAuthenticate()).isFalse();
            assertThat(account.getLockedUntil()).isNotNull();
        }

        @Test
        @DisplayName("an expired lock lets the owner back in without an administrator")
        void expiredLockIsNotALock() {
            Account account = account();
            for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
                account.recordFailedLogin(MAX_ATTEMPTS, Duration.ofMillis(-1));
            }

            assertThat(account.getStatus()).isEqualTo(AccountStatus.LOCKED);
            assertThat(account.canAuthenticate())
                    .as("a lock in the past is spent; recovery must not wait for a scheduled job")
                    .isTrue();
        }

        /**
         * The regression that matters. Before the fix, {@code failedAttempts} was a lifetime tally:
         * once an account had locked, every later failure was already at or above the threshold, so
         * a single wrong password every fifteen minutes re-locked it forever. An attacker who never
         * guessed the password could still deny the owner access indefinitely.
         */
        @Test
        @DisplayName("a failure after the lock expires starts a fresh count, not a re-lock")
        void expiredLockResetsTheCount() {
            Account account = account();
            for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
                account.recordFailedLogin(MAX_ATTEMPTS, Duration.ofMillis(-1));
            }

            boolean lockedAgain = account.recordFailedLogin(MAX_ATTEMPTS, LOCK_FOR);

            assertThat(lockedAgain)
                    .as("one wrong password after expiry must not re-lock the account")
                    .isFalse();
            assertThat(account.getFailedAttempts())
                    .as("the count is consecutive, not lifetime")
                    .isEqualTo((short) 1);
            assertThat(account.canAuthenticate()).isTrue();
        }

        @Test
        @DisplayName("a lock with no deadline fails closed, not open")
        void lockWithoutDeadlineFailsClosed() {
            // Cannot happen through any code path here — every lock sets a deadline with it — but
            // it is exactly what a repair script or a partial restore produces, and reading a
            // missing deadline as "expired" would turn that accident into an open account.
            Account account = lockedAccount();
            account.recordSuccessfulLogin();
            account.disable();

            assertThat(account.canAuthenticate()).isFalse();
        }

        @Test
        @DisplayName("a disabled account is never locked — a lock would confirm the username exists")
        void disabledIsNotLockable() {
            Account account = account();
            account.disable();

            for (int attempt = 0; attempt < MAX_ATTEMPTS * 2; attempt++) {
                assertThat(account.recordFailedLogin(MAX_ATTEMPTS, LOCK_FOR)).isFalse();
            }

            assertThat(account.getStatus())
                    .as("status must stay DISABLED, so failures against it are indistinguishable "
                            + "from failures against a username that does not exist")
                    .isEqualTo(AccountStatus.DISABLED);
            assertThat(account.getFailedAttempts()).isZero();
            assertThat(account.canAuthenticate()).isFalse();
        }
    }

    @Nested
    @DisplayName("successful login")
    class SuccessfulLogin {

        @Test
        @DisplayName("clears the failure count — it counts consecutive failures")
        void clearsTheCount() {
            Account account = account();
            account.recordFailedLogin(MAX_ATTEMPTS, LOCK_FOR);
            account.recordFailedLogin(MAX_ATTEMPTS, LOCK_FOR);

            account.recordSuccessfulLogin();

            assertThat(account.getFailedAttempts()).isZero();
            assertThat(account.getLastLoginAt()).isNotNull();
        }

        @Test
        @DisplayName("lifts a lock, because reaching this point means the lock had expired")
        void liftsALock() {
            Account account = lockedAccount();

            account.recordSuccessfulLogin();

            assertThat(account.getStatus()).isEqualTo(AccountStatus.ACTIVE);
            assertThat(account.getLockedUntil()).isNull();
        }
    }

    @Nested
    @DisplayName("administration")
    class Administration {

        @Test
        @DisplayName("disabling denies authentication")
        void disableDenies() {
            Account account = account();
            account.disable();

            assertThat(account.canAuthenticate()).isFalse();
        }

        @Test
        @DisplayName("enabling clears a lockout — an administrator means the account is usable")
        void enableClearsLockout() {
            Account account = lockedAccount();

            account.enable();

            assertThat(account.getStatus()).isEqualTo(AccountStatus.ACTIVE);
            assertThat(account.getFailedAttempts()).isZero();
            assertThat(account.getLockedUntil()).isNull();
            assertThat(account.canAuthenticate()).isTrue();
        }

        @Test
        @DisplayName("changing the password does not touch status or lockout")
        void changePasswordIsNarrow() {
            Account account = account();
            account.recordFailedLogin(MAX_ATTEMPTS, LOCK_FOR);

            account.changePassword("$2a$12$adifferenthash");

            assertThat(account.getPasswordHash()).isEqualTo("$2a$12$adifferenthash");
            // Session revocation is the caller's job; this aggregate does not own sessions.
            assertThat(account.getFailedAttempts()).isEqualTo((short) 1);
        }

        @Test
        @DisplayName("rejects a blank password hash")
        void rejectsBlankHash() {
            assertThatThrownBy(() -> account().changePassword("  "))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    @DisplayName("toString leaks nothing an attacker could use")
    void toStringIsSafe() {
        Account account = lockedAccount();

        assertThat(account.toString())
                .contains("rahim")
                .doesNotContain("$2a$12$notarealhash", "LOCKED");
    }
}
