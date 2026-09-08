package com.oakebase.supplier.internal.web.request;

import com.oakebase.shared.Address;
import com.oakebase.shared.AddressType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

public record UpdateSupplierAddressRequest(
        @NotNull AddressType addressType,
        @Valid Address address,
        Boolean isDefault) {

    public boolean isDefaultOrFalse() {
        return Boolean.TRUE.equals(isDefault);
    }
}
