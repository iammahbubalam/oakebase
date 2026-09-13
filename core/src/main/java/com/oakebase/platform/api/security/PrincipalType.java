package com.oakebase.platform.api.security;

/**
 * Which population a caller belongs to. Carried in the token's {@code typ} claim and used to pick
 * the {@link PrincipalResolver} that can turn an id into grants.
 *
 * <p>These are separate realms, not roles. Each is owned by a different module, keeps its accounts
 * in its own table, and has a different lifecycle — an administrator creates staff, customers
 * create themselves. A bug in customer sign-up must have no path to the table that grants
 * {@code ACCOUNTING.POST}.
 *
 * <p>The industry calls this split workforce identity versus CIAM and treats them as separate
 * disciplines. Only {@link #STAFF} exists in V1; the others are declared so the token claim and
 * the resolver dispatch are right from the first release rather than retrofitted.
 */
public enum PrincipalType {

    /** Employees. Roles and scopes, created by an administrator. Owned by {@code identity}. */
    STAFF,

    /** Storefront accounts. Self-registered, authorization limited to their own records. Owned by {@code ecom}. */
    CUSTOMER,

    /** Supplier portal logins. Authorization limited to their own partner record. Owned by {@code partner}. */
    PARTNER
}
