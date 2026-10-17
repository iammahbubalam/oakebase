package com.oakebase.customer.api.view;

import com.oakebase.shared.Address;
import org.jspecify.annotations.Nullable;
import com.oakebase.shared.AddressType;

import java.util.UUID;

public record CustomerAddressView(
        UUID id,
        UUID customerId,
        AddressType addressType,
        Address address,
        boolean isDefault,
        /* The address's place on the map, or {@code null} when none has been saved (core plan 31). */
        @Nullable GeoPointView point,
        long version) {
}
