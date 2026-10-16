package com.oakebase.platform.internal.time;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * The deployment's date limits (core plan 27), bound from {@code oakebase.business-date.*}.
 *
 * @param maxFuture   how far ahead of now a ledger fact may be dated. Default 24 hours: covers every timezone and a clock a
 *                    few hours off; "tomorrow" is never a real posting date.
 * @param maxBackdate how far back a ledger fact may be dated, or {@code null} for no window (the default). Back-dating is
 *                    already governed by closing fiscal periods; a window on top is a posting-window policy some businesses
 *                    want and others do not.
 */
@ConfigurationProperties("oakebase.business-date")
public record BusinessDateProperties(@Nullable Duration maxFuture, @Nullable Duration maxBackdate) {

    public BusinessDateProperties {
        maxFuture = maxFuture == null ? Duration.ofHours(24) : maxFuture;
        if (maxFuture.isNegative()) {
            throw new IllegalArgumentException("oakebase.business-date.max-future must not be negative");
        }
        if (maxBackdate != null && (maxBackdate.isNegative() || maxBackdate.isZero())) {
            throw new IllegalArgumentException("oakebase.business-date.max-backdate must be positive, or empty for no window");
        }
    }
}
