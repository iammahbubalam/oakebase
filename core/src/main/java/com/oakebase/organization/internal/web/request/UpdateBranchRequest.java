package com.oakebase.organization.internal.web.request;

import com.oakebase.shared.Address;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Code and owning organization are absent: a branch never moves between organizations. */
public record UpdateBranchRequest(
        @NotBlank @Size(max = 200) String name,
        @Valid Address address,
        @Size(max = 50) String phone,
        @Email @Size(max = 200) String email) {
}
