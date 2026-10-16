package com.oakebase.platform;

import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.internal.time.BusinessDateProperties;
import com.oakebase.platform.internal.time.BusinessDatePolicy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Core plan 27, with a fixed clock: the rule is a comparison and nothing else, so every edge is testable in milliseconds.
 */
@DisplayName("business date policy")
class BusinessDatePolicyTest {

    private static final Instant NOW = Instant.parse("2026-10-16T12:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private static BusinessDatePolicy policy(Duration future, Duration back) {
        return new BusinessDatePolicy(CLOCK, new BusinessDateProperties(future, back));
    }

    @Test
    @DisplayName("defaults: 24 hours ahead is accepted, 24 hours and a second is refused, no back window")
    void futureLimit() {
        BusinessDatePolicy defaults = policy(null, null);
        assertThatCode(() -> defaults.requireAcceptable(NOW.plus(Duration.ofHours(24)), false)).doesNotThrowAnyException();
        assertThatThrownBy(() -> defaults.requireAcceptable(NOW.plus(Duration.ofHours(24)).plusSeconds(1), false))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).errorCode()).isEqualTo(CommonError.DATE_TOO_FAR_AHEAD);
        assertThatCode(() -> defaults.requireAcceptable(Instant.parse("1990-01-01T00:00:00Z"), false))
                .as("no back window by default - closing fiscal periods governs the past").doesNotThrowAnyException();
    }

    @Test
    @DisplayName("the refusal names the date, the limit and the server's time, and carries them as details")
    void messageAndDetails() {
        DomainException refused = (DomainException) org.junit.jupiter.api.Assertions.assertThrows(DomainException.class,
                () -> policy(null, null).requireAcceptable(Instant.parse("2062-01-01T00:00:00Z"), false));
        assertThat(refused.getMessage()).contains("2062-01-01").contains("1 day(s)").contains("2026-10-16T12:00:00Z");
        assertThat(refused.details()).containsEntry("occurredAt", "2062-01-01T00:00:00Z")
                .containsEntry("latestAccepted", "2026-10-17T12:00:00Z");
    }

    @Test
    @DisplayName("a configured back window refuses what is older, accepts what is inside, and the edge is inclusive")
    void backWindow() {
        BusinessDatePolicy windowed = policy(null, Duration.ofDays(30));
        assertThatCode(() -> windowed.requireAcceptable(NOW.minus(Duration.ofDays(30)), false)).doesNotThrowAnyException();
        assertThatCode(() -> windowed.requireAcceptable(NOW.minus(Duration.ofDays(5)), false)).doesNotThrowAnyException();
        assertThatThrownBy(() -> windowed.requireAcceptable(NOW.minus(Duration.ofDays(30)).minusSeconds(1), false))
                .extracting(e -> ((DomainException) e).errorCode()).isEqualTo(CommonError.DATE_TOO_FAR_BACK);
    }

    @Test
    @DisplayName("a historical fact (an opening balance) skips the back window, never the future limit")
    void historicalSkipsOnlyTheBackWindow() {
        BusinessDatePolicy windowed = policy(null, Duration.ofDays(30));
        assertThatCode(() -> windowed.requireAcceptable(Instant.parse("2026-07-01T00:00:00Z"), true)).doesNotThrowAnyException();
        assertThatThrownBy(() -> windowed.requireAcceptable(NOW.plus(Duration.ofDays(3)), true))
                .extracting(e -> ((DomainException) e).errorCode()).isEqualTo(CommonError.DATE_TOO_FAR_AHEAD);
    }

    @Test
    @DisplayName("nonsense settings are refused at startup, not discovered at the first posting")
    void badSettings() {
        assertThatThrownBy(() -> new BusinessDateProperties(Duration.ofHours(-1), null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BusinessDateProperties(null, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
