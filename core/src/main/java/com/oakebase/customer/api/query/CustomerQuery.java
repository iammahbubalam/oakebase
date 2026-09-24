package com.oakebase.customer.api.query;

import com.oakebase.customer.api.view.CustomerView;

import java.util.Optional;
import java.util.UUID;

/**
 * What other modules may ask about customers. Kept to what callers actually use — {@code sales}
 * needs existence and organization checks, and the counter's phone lookup (plan 16).
 */
public interface CustomerQuery {

    Optional<CustomerView> findById(UUID id);

    boolean existsAndActive(UUID id);

    Optional<UUID> organizationOf(UUID customerId);

    /**
     * The live customer in this organization with this phone number, if any — an archived customer
     * has released their number and is never returned. The number is normalized first, so any
     * spacing or dashes match.
     *
     * @throws com.oakebase.platform.api.error.DomainException
     *         {@code CUSTOMER.PHONE_INVALID} if {@code phone} is not a phone number
     */
    Optional<CustomerView> findByPhone(UUID organizationId, String phone);
}
