package com.oakebase.sales.api.type;

/**
 * A {@code RecurringOrderTemplate}'s own lifecycle (plan 14) — a saved prefill a human reads back
 * and feeds into a {@code quick-sale} or staged order call, never anything a scheduler drives.
 * {@link #ARCHIVED} is terminal: a retired template is not reactivated, a new one is created.
 */
public enum RecurringOrderTemplateStatus {
    ACTIVE,
    PAUSED,
    ARCHIVED
}
