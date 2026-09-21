package com.oakebase.sales.api.type;

/**
 * How often a {@code RecurringOrderTemplate} recurs (plan 14). Deliberately minimal — a specific
 * day of the week for {@link #WEEKLY}, nothing richer (every N weeks, specific calendar dates) until
 * real usage shows it's needed.
 */
public enum Frequency {
    DAILY,
    WEEKLY
}
