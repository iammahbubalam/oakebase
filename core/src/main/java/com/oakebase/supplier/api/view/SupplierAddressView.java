package com.oakebase.supplier.api.view;

import com.oakebase.shared.Address;
import com.oakebase.shared.AddressType;

import java.util.UUID;

public record SupplierAddressView(
        UUID id,
        UUID supplierId,
        AddressType addressType,
        Address address,
        boolean isDefault,
        long version) {
}
