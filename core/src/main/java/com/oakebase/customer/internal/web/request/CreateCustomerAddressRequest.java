package com.oakebase.customer.internal.web.request;

import com.oakebase.shared.Address;
import com.oakebase.shared.AddressType;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

public record CreateCustomerAddressRequest(
        @NotNull AddressType addressType,
        @Valid Address address,
        Boolean isDefault,
        @Valid SetAddressPointRequest point) {

    /** A convenience for the controller, not a field: without {@code @JsonIgnore} Jackson (and so the
     *  OpenAPI document) treats it as a {@code defaultOrFalse} property that the server then refuses. */
    @JsonIgnore
    public boolean isDefaultOrFalse() {
        return Boolean.TRUE.equals(isDefault);
    }
}
