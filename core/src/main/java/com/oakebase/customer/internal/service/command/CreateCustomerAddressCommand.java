package com.oakebase.customer.internal.service.command;

import com.oakebase.shared.Address;
import com.oakebase.shared.AddressType;
import org.jspecify.annotations.Nullable;

public record CreateCustomerAddressCommand(
        AddressType addressType,
        Address address,
        boolean isDefault,
        /* Optional: an address may be created with its place on the map (core plan 31). */
        @Nullable SetAddressPointCommand point) {
}
