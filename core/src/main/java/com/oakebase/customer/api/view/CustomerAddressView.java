package com.oakebase.customer.api.view;

import com.oakebase.shared.Address;
import com.oakebase.shared.AddressType;

import java.util.UUID;

public record CustomerAddressView(
        UUID id,
        UUID customerId,
        AddressType addressType,
        Address address,
        boolean isDefault,
        long version) {
}
