package com.oakebase.customer.api.query;

import com.oakebase.customer.api.view.CustomerSummary;
import com.oakebase.customer.api.view.DeliveryPointView;
import com.oakebase.customer.api.view.CustomerView;

import java.util.Collection;
import java.util.Map;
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

    /**
     * Code and name for each id that exists — in one query, however many ids (core plan 19a), so a
     * page of documents costs one lookup per referenced type, not one per row. Ids that do not exist
     * are simply absent from the map; an empty collection runs no query. No permission check, like
     * every published query here: the calling service has already authorized its caller for the
     * document that references these ids.
     */
    Map<UUID, CustomerSummary> summariesOf(Collection<UUID> ids);

    /**
     * Where to deliver to each customer that has a mapped address (core plan 31) - one query for the whole
     * collection. A customer with no address that has a map point is simply absent. No permission check, like every
     * published query here: the calling service has already authorized its caller for the document that references
     * these ids.
     */
    Map<UUID, DeliveryPointView> deliveryPointsOf(Collection<UUID> customerIds);
}
