package com.oakebase.customer.api.query;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

/**
 * The one thing the sales flow actually needs (spec §4.3, §10.2): a customer's credit ceiling.
 * Deliberately its own small interface, not folded into {@link CustomerQuery} — {@code sales}'s
 * confirmation check wants exactly this fact and nothing else about a customer.
 *
 * <p>Never an exposure figure — what is currently owed is {@code accounting}'s question, over the
 * general ledger, once it exists (rule 1). {@code sales}'s confirmation check reads both.
 */
public interface CreditPolicyQuery {

    /** Empty for an archived or nonexistent customer — the safe, closed answer for a credit check. */
    Optional<BigDecimal> creditLimitOf(UUID customerId);
}
