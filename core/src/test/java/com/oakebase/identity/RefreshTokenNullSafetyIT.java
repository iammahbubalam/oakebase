package com.oakebase.identity;

import com.oakebase.identity.internal.error.IdentityError;
import com.oakebase.identity.internal.service.RefreshTokenService;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Missing input on the session endpoints.
 *
 * <p>These are public methods on a public service, and their guards used to live one class away in
 * {@code AuthenticationService}. A null therefore reached {@code TokenHashing}, threw a
 * {@code NullPointerException}, was caught by a {@code catch (Exception)} and re-thrown as
 * {@code IllegalStateException("SHA-256 unavailable")} — which has no exception handler and so
 * became a <strong>500</strong>, with a message blaming a JVM crypto fault that did not exist.
 *
 * <p>A missing credential is a 401, not a server error. It also must not be distinguishable from a
 * wrong one: "your token was blank" and "your token was invalid" are different answers, and the
 * difference is information.
 */
@DisplayName("session input handling")
class RefreshTokenNullSafetyIT extends AbstractIntegrationTest {

    @Autowired
    private RefreshTokenService sessions;

    @Autowired
    private JdbcTemplate jdbc;

    @Nested
    @DisplayName("rotate")
    class Rotate {

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"   "})
        @DisplayName("a missing token is INVALID_SESSION, never a server error")
        void missingToken(String token) {
            assertThatThrownBy(() -> sessions.rotate(token, "device", "127.0.0.1"))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(IdentityError.INVALID_SESSION);
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"   "})
        @DisplayName("a missing device id is INVALID_SESSION, never a server error")
        void missingDeviceId(String deviceId) {
            assertThatThrownBy(() -> sessions.rotate("some-token", deviceId, "127.0.0.1"))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(IdentityError.INVALID_SESSION);
        }

        @Test
        @DisplayName("a missing token answers exactly as an invented one does")
        void missingIsIndistinguishableFromWrong() {
            // Otherwise the pair of responses tells a caller which of the two things went wrong,
            // and "your token was blank" is a different answer from "your token was not real".
            String blank = codeOf(() -> sessions.rotate("  ", "device", "127.0.0.1"));
            String invented = codeOf(() -> sessions.rotate("never-existed", "device", "127.0.0.1"));

            assertThat(blank).isEqualTo(invented);
        }

        @Test
        @DisplayName("a null ip is accepted — it is display-only")
        void nullIpIsFine() {
            // getRemoteAddr() can return null, and an unknown address must not stop a refresh.
            UUID account = TestIdentities.account(jdbc, "nullip");
            String token = sessions.issue(account, "device", "Phone", null);

            assertThatCode(() -> sessions.rotate(token, "device", null))
                    .doesNotThrowAnyException();
        }
    }

    @Nested
    @DisplayName("issue")
    class Issue {

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"   "})
        @DisplayName("refuses to issue a token bound to no device")
        void requiresDeviceId(String deviceId) {
            // A token bound to nothing is not bound. Letting a null through would store the hash
            // of the string "null", which every other null-passing caller would then match.
            UUID account = TestIdentities.account(jdbc, "nodevice");

            assertThatThrownBy(() -> sessions.issue(account, deviceId, "Phone", "127.0.0.1"))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(IdentityError.DEVICE_ID_REQUIRED);
        }

        @Test
        @DisplayName("a null device label is accepted — it is display-only")
        void nullLabelIsFine() {
            UUID account = TestIdentities.account(jdbc, "nolabel");

            assertThatCode(() -> sessions.issue(account, "device", null, null))
                    .doesNotThrowAnyException();
        }
    }

    @Nested
    @DisplayName("revoke")
    class Revoke {

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"   "})
        @DisplayName("signing out with nothing to sign out is not an error")
        void missingTokenIsSilent(String token) {
            // Logging out is idempotent. A client retrying after a dropped response, or one that
            // never had a token, must not be handed a failure for succeeding.
            assertThatCode(() -> sessions.revoke(token)).doesNotThrowAnyException();
        }

        @Test
        @DisplayName("ending a session with null ids answers false, not an exception")
        void nullSessionIdsAreFalse() {
            assertThat(sessions.revokeSession(null, null)).isFalse();
            assertThat(sessions.revokeSession(UUID.randomUUID(), null)).isFalse();
        }
    }

    private String codeOf(Runnable call) {
        try {
            call.run();
            throw new AssertionError("expected a refusal");
        } catch (DomainException e) {
            return e.errorCode().code();
        }
    }
}
