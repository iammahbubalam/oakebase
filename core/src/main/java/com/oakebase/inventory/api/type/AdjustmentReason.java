package com.oakebase.inventory.api.type;

/**
 * Why a stock adjustment happened — the vocabulary a report, and eventually accounting's posting,
 * groups by. Confirmed directly with the human: process loss, batch spoilage and damaged customer
 * returns all need to be summed by cause, not re-read as prose. See
 * {@code docs/core/plans/09-inventory.md}'s "Why" for the reasoning, including why {@link #CUSTOMER_RETURN}
 * does not conflict with the deferred returns/credit-note feature (spec Q-6).
 *
 * <p>{@link #WASTAGE}, {@link #DAMAGE}, {@link #PROCESS_LOSS}, {@link #EXPIRY}, {@link #THEFT} and {@link #TRANSIT_LOSS}
 * are valid only on an {@code ADJUSTMENT_OUT}; {@link #OPENING_BALANCE} and {@link #CUSTOMER_RETURN}
 * only on an {@code ADJUSTMENT_IN}; {@link #RECOUNT} and {@link #OTHER} on either, because a
 * physical count can find more stock or less. Enforced identically by a database {@code CHECK} —
 * this enum and that constraint must never drift, and adding a value means updating both together.
 */
public enum AdjustmentReason {

    /** Spoilage, or stock that has gone off — ADJUSTMENT_OUT only. */
    WASTAGE,

    /** Breakage or a leak — ADJUSTMENT_OUT only. */
    DAMAGE,

    /** Loss incidental to a process — repacking, decanting — ADJUSTMENT_OUT only. */
    PROCESS_LOSS,

    /** Past shelf life — ADJUSTMENT_OUT only. */
    EXPIRY,

    /** ADJUSTMENT_OUT only. */
    THEFT,

    /** The first movement for a product/location/batch — ADJUSTMENT_IN only. */
    OPENING_BALANCE,

    /**
     * Stock physically returned by a customer. A reason code on a plain ADJUSTMENT_IN, not a
     * returns feature — spec Q-6: "signed ledger movements mean returns are data, not a new
     * feature." ADJUSTMENT_IN only.
     */
    CUSTOMER_RETURN,

    /** A physical count found a different quantity than the system recorded. Either direction. */
    RECOUNT,

    /**
     * Stock that was dispatched but did not arrive in full — written off from the in-transit location
     * when a transfer is received short. ADJUSTMENT_OUT only, and posted by the transfer itself, never
     * chosen by a person.
     */
    TRANSIT_LOSS,

    /** Either direction. */
    OTHER
}
