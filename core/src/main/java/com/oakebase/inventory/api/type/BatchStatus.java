package com.oakebase.inventory.api.type;

/**
 * A batch's lifecycle — genuinely three states, not the two {@code shared.LifecycleStatus} gives
 * every other master-data entity. {@link #EXPIRED} is a scheduled transition (the next inventory
 * plan, alongside reservations); {@link #BLOCKED} is a manual hold, e.g. a recall.
 */
public enum BatchStatus {

    ACTIVE,
    EXPIRED,
    BLOCKED;

    /** Whether an issue may be posted against a batch in this state. */
    public boolean isIssuable() {
        return this == ACTIVE;
    }
}
