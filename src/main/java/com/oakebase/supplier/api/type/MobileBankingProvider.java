package com.oakebase.supplier.api.type;

/**
 * Mobile banking is a normal, often primary, settlement channel for smaller vendors and individual
 * farmers in this market — not a secondary fallback to bank transfer. Only meaningful when
 * {@link PreferredPaymentMethod#MOBILE_BANKING} is set, but not enforced as a cross-field rule —
 * see {@code Supplier}'s javadoc on why identity/settlement fields are not cross-validated.
 */
public enum MobileBankingProvider {
    BKASH,
    NAGAD,
    ROCKET,
    OTHER
}
