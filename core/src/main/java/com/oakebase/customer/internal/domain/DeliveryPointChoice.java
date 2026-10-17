package com.oakebase.customer.internal.domain;

import com.oakebase.shared.AddressType;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Which of a customer's addresses is the place to deliver to (core plan 31) - one rule, pure, so it can be tested
 * without a database. Only addresses that have a map point are candidates, ranked:
 *
 * <ol start="0">
 *   <li>the default <strong>shipping</strong> address,</li>
 *   <li>the default address of any other type,</li>
 *   <li>a shipping address,</li>
 *   <li>any address with a point.</li>
 * </ol>
 *
 * <p>Within a rank the oldest address wins, so the answer does not change when an unrelated address is added.
 */
public final class DeliveryPointChoice {

    private static final Comparator<CustomerAddress> ORDER = Comparator
            .comparingInt(DeliveryPointChoice::rank)
            .thenComparing(CustomerAddress::getCreatedAt)
            .thenComparing(CustomerAddress::getId);

    private DeliveryPointChoice() {
    }

    public static Optional<CustomerAddress> best(List<CustomerAddress> addresses) {
        return addresses.stream().filter(CustomerAddress::hasPoint).min(ORDER);
    }

    static int rank(CustomerAddress address) {
        boolean shipping = address.getAddressType() == AddressType.SHIPPING;
        if (address.isDefault()) {
            return shipping ? 0 : 1;
        }
        return shipping ? 2 : 3;
    }
}
