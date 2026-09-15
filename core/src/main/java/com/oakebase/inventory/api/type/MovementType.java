package com.oakebase.inventory.api.type;

/**
 * How a signed stock movement changes a balance. Published, because a caller reading
 * {@code StockMovementView} needs to know what it is looking at.
 *
 * <p>A fixed V1 list, not the fully open one spec §8.1 describes in the abstract — see
 * {@code docs/core/plans/09-inventory.md}'s "Why". Widening it later is a migration adding a value to a
 * {@code CHECK}, not a redesign; returns, wastage, spoilage and shrinkage are {@link #ADJUSTMENT_IN}
 * / {@link #ADJUSTMENT_OUT} with a reason, not new types.
 */
public enum MovementType {

    /** Stock coming in against a purchasing/production document. No HTTP endpoint yet — no caller. */
    RECEIPT,

    /** Stock going out against a sales/consumption document. No HTTP endpoint yet — no caller. */
    ISSUE,

    /** A manual increase — opening balance, recount gain, a customer return. */
    ADJUSTMENT_IN,

    /** A manual decrease — wastage, damage, process loss, theft, a recount loss. */
    ADJUSTMENT_OUT,

    /** The receiving half of a transfer between two warehouses. */
    TRANSFER_IN,

    /** The sending half of a transfer between two warehouses. */
    TRANSFER_OUT;

    /** Whether this type increases (true) or decreases (false) a balance. Signed quantity mirrors it. */
    public boolean isReceiving() {
        return this == RECEIPT || this == ADJUSTMENT_IN || this == TRANSFER_IN;
    }
}
