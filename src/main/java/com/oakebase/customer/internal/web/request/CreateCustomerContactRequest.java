package com.oakebase.customer.internal.web.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateCustomerContactRequest(
        @NotBlank @Size(max = 200) String name,
        @Size(max = 100) String designation,
        @Size(max = 50) String phone,
        @Email @Size(max = 200) String email,
        Boolean primary) {

    public boolean primaryOrFalse() {
        return Boolean.TRUE.equals(primary);
    }
}
