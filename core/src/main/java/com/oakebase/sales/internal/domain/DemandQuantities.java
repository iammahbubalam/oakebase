package com.oakebase.sales.internal.domain;

import java.math.BigDecimal;

/**
 * What is wanted of one product at one place on one day, by where the want comes from (core plan 30) - a value with
 * the arithmetic of the demand view and nothing else, so the rules can be tested without a database. All quantities
 * are in the product's base unit.
 *
 * <ul>
 *   <li>{@code subscription} - a standing order due that day that nobody has prepared a draft for yet;</li>
 *   <li>{@code drafted} - orders still in DRAFT for that day (a prepared subscription is one of these, counted there
 *       and never again as a subscription);</li>
 *   <li>{@code committed} - confirmed or part-delivered orders for that day, what is still to go out. Their stock is
 *       already reserved, so it is shown but is not asked of the shelf a second time.</li>
 * </ul>
 */
public record DemandQuantities(BigDecimal subscription, BigDecimal drafted, BigDecimal committed) {

    public DemandQuantities plus(DemandQuantities other) {
        return new DemandQuantities(subscription.add(other.subscription), drafted.add(other.drafted),
                committed.add(other.committed));
    }

    public static DemandQuantities ofSubscription(BigDecimal quantity) {
        return new DemandQuantities(quantity, BigDecimal.ZERO, BigDecimal.ZERO);
    }

    public static DemandQuantities ofOrders(BigDecimal drafted, BigDecimal committed) {
        return new DemandQuantities(BigDecimal.ZERO, drafted, committed);
    }

    /** What still has to come off the shelf: confirmed orders already hold their stock, the rest does not. */
    public BigDecimal needsStock() {
        return subscription.add(drafted);
    }

    /**
     * How much of {@link #needsStock()} the shelf cannot cover. {@code available} is on-hand minus reserved, which can be
     * negative after a recorded loss; a deficit already there does not make tomorrow's want bigger, so it counts as zero.
     */
    public BigDecimal shortfall(BigDecimal available) {
        BigDecimal free = available.signum() < 0 ? BigDecimal.ZERO : available;
        BigDecimal short_ = needsStock().subtract(free);
        return short_.signum() < 0 ? BigDecimal.ZERO : short_;
    }
}
