package com.oakebase.sales.api.type;

/**
 * When one slot of a delivery template falls due (plan 16). One template holds any mix of these,
 * so "Monday 5 L, Thursday 3 L, and 10 L on the 1st" is one customer's one template.
 */
public enum DeliverySlotKind {
    /** Every day. */
    DAILY,
    /** One day of the week — ISO-8601, 1 = Monday .. 7 = Sunday. */
    WEEKDAY,
    /** One day of the month, 1..31; a day past a short month's end means that month's last day. */
    MONTH_DAY,
    /** One calendar date. */
    DATE
}
