package com.oakebase.customer.internal.service.command;

import com.oakebase.shared.Address;
import com.oakebase.shared.AddressType;

public record UpdateCustomerAddressCommand(
        AddressType addressType,
        Address address,
        boolean isDefault) {
}
