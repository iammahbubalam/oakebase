package com.oakebase.organization.api.type;

/**
 * What a location is allowed to do (core plan 25, rule 18). The location must be <em>able</em>, then
 * the person must be <em>allowed</em> — each module checks its own capability in its application
 * service.
 *
 * <p>Only what code checks today. {@code PRODUCE}, {@code POS}, {@code SERVICE} and the like arrive with
 * the module that checks them, by adding a constant here and widening the two {@code CHECK} lists in
 * {@code V2__organization.sql}. Clients should treat an unknown value gracefully.
 */
public enum LocationCapability {

    /** Stock can arrive here: a receipt, a positive adjustment, a transfer's destination. Stock can always leave. */
    HOLD_STOCK,

    /** A sale can be made here: a new order, a quick sale. Sales checks it. */
    SELL,

    /** Goods can come in here from a supplier: a goods receipt, a direct purchase. Purchasing checks it. */
    RECEIVE
}
