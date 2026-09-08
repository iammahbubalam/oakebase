package com.oakebase.shared;

/**
 * What an address is for, on a row that can hold more than one — a supplier's registered address
 * and its shipping address are not the same fact.
 *
 * <p>Lives in {@code shared}, same reasoning as {@link LifecycleStatus}: {@code supplier} and
 * {@code customer} both need this identical set, and writing it once here means they cannot drift
 * apart the way two independently-declared enums eventually would.
 *
 * <p>Stored as {@code varchar} with a {@code CHECK} constraint — never an ordinal.
 */
public enum AddressType {
    BILLING,
    SHIPPING,
    REGISTERED,
    OTHER
}
