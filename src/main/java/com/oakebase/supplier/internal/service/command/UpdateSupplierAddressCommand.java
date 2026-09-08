package com.oakebase.supplier.internal.service.command;

import com.oakebase.shared.Address;
import com.oakebase.shared.AddressType;

public record UpdateSupplierAddressCommand(
        AddressType addressType,
        Address address,
        boolean isDefault) {
}
