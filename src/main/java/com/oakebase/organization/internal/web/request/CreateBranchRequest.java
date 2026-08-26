package com.oakebase.organization.internal.web.request;

import com.oakebase.shared.Address;
import com.oakebase.shared.Code;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record CreateBranchRequest(
        @NotNull UUID organizationId,
        @NotNull Code code,
        @NotBlank @Size(max = 200) String name,
        @Valid Address address,
        @Size(max = 50) String phone,
        @Email @Size(max = 200) String email) {
}
