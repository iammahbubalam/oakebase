package com.oakebase.sales.internal.domain;

import com.oakebase.platform.api.error.DomainException;
import org.jspecify.annotations.Nullable;

import java.time.LocalDate;

import static com.oakebase.sales.internal.error.SalesError.DELIVERY_DATE_INVALID;

/**
 * The one rule about the day a hand-made order is for (core plan 32): not before the day the order was taken, and not more
 * than a year after it. Pure, so it is tested without a database; the caller supplies the order's day already worked out in
 * the organization's own timezone (an order recorded at 18:30 UTC is the next day in Dhaka).
 *
 * <p>Both bounds catch typos - a delivery before the order existed, or the wrong year - and neither depends on "today":
 * an order may legitimately be recorded for a back-dated business day, and its delivery day is then judged against that.
 */
public final class DeliveryDates {

    /** A year and a day: far enough for any real standing arrangement, near enough to catch a wrong year. */
    public static final int MAX_DAYS_AHEAD = 366;

    private DeliveryDates() {
    }

    /**
     * @param orderDay    the local date the order was taken
     * @param deliveryDay the day it is for, or {@code null} for "no particular day" (the order belongs to its own day)
     * @throws DomainException {@code SALES.DELIVERY_DATE_INVALID}
     */
    public static void require(LocalDate orderDay, @Nullable LocalDate deliveryDay) {
        if (deliveryDay == null) {
            return;
        }
        if (deliveryDay.isBefore(orderDay)) {
            throw new DomainException(DELIVERY_DATE_INVALID,
                    "the delivery day " + deliveryDay + " is before the day the order is taken (" + orderDay + ")");
        }
        if (deliveryDay.isAfter(orderDay.plusDays(MAX_DAYS_AHEAD))) {
            throw new DomainException(DELIVERY_DATE_INVALID,
                    "the delivery day " + deliveryDay + " is more than " + MAX_DAYS_AHEAD
                            + " days after the day the order is taken (" + orderDay + ")");
        }
    }
}
