package com.oakebase.purchasing.internal.web.request;

/** Upper bound on the matches one payment request may make: each is locked and checked inside one transaction. */
final class PaymentAllocationLimits {

    static final int MAX_ALLOCATIONS = 200;

    private PaymentAllocationLimits() {
    }
}
