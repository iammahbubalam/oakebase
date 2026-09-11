package com.oakebase.accounting.internal.web.request;

import com.oakebase.accounting.api.type.AccountRole;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/** Code, organization, type and normal balance are absent — none of them change after creation. */
public record UpdateAccountRequest(
        @NotBlank @Size(max = 200) String name,
        UUID parentId,
        @NotNull Boolean postable,
        AccountRole role) {
}
