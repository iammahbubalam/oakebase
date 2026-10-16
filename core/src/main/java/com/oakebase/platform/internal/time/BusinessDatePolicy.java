package com.oakebase.platform.internal.time;

import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.time.BusinessDates;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;

/**
 * The one definition of "a date the business can believe" (core plan 27): a pure comparison against an injected
 * {@link Clock}, so every rule about "now" is testable with a fixed one. No repository, no security context.
 */
@Component
public class BusinessDatePolicy implements BusinessDates {

    private final Clock clock;
    private final BusinessDateProperties limits;

    public BusinessDatePolicy(Clock clock, BusinessDateProperties limits) {
        this.clock = clock;
        this.limits = limits;
    }

    @Override
    public void requireAcceptable(Instant occurredAt, boolean historical) {
        Objects.requireNonNull(occurredAt, "occurredAt");
        Instant now = clock.instant();
        Instant latest = now.plus(limits.maxFuture());
        if (occurredAt.isAfter(latest)) {
            throw new DomainException(CommonError.DATE_TOO_FAR_AHEAD,
                    "the date " + occurredAt + " is more than " + describe(limits.maxFuture())
                            + " in the future (the server's time is " + now + ")",
                    Map.of("occurredAt", occurredAt.toString(), "latestAccepted", latest.toString()));
        }
        Duration window = limits.maxBackdate();
        if (!historical && window != null && occurredAt.isBefore(now.minus(window))) {
            Instant earliest = now.minus(window);
            throw new DomainException(CommonError.DATE_TOO_FAR_BACK,
                    "the date " + occurredAt + " is older than the posting window of " + describe(window)
                            + " (the server's time is " + now + ")",
                    Map.of("occurredAt", occurredAt.toString(), "earliestAccepted", earliest.toString()));
        }
    }

    private static String describe(Duration duration) {
        return duration.toHours() % 24 == 0 && duration.toHours() >= 24
                ? duration.toDays() + " day(s)" : duration.toHours() + " hour(s)";
    }
}
