package com.oakebase.inventory.api.type;

/**
 * A hold's lifecycle — {@link #ACTIVE} is the only non-terminal state; every other value is a
 * one-way transition out of it (plan 11).
 */
public enum ReservationStatus {

    ACTIVE,
    CONSUMED,
    RELEASED,
    EXPIRED;

    public boolean isTerminal() {
        return this != ACTIVE;
    }
}
