package com.oakebase.customer.internal.web.request;

import com.oakebase.shared.Address;
import com.oakebase.shared.AddressType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

public record UpdateCustomerAddressRequest(
        @NotNull AddressType addressType,
        @Valid Address address,
        Boolean isDefault) {

    public boolean isDefaultOrFalse() {
        return Boolean.TRUE.equals(isDefault);
    }
}
