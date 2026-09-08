package com.oakebase.customer.api.type;

/**
 * Where this row came from. {@code ECOMMERCE} plus {@code Customer.externalReference} is what a
 * future web-store sync will use to upsert idempotently rather than duplicate on every run — the
 * sync itself is not built yet (plan 07's "out of scope").
 */
public enum CustomerSource {
    MANUAL,
    ECOMMERCE,
    REFERRAL,
    WALK_IN,
    CAMPAIGN,
    OTHER
}
