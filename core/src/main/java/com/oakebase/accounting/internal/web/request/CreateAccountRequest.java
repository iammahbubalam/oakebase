package com.oakebase.accounting.internal.web.request;

import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.type.AccountType;
import com.oakebase.accounting.api.type.NormalBalance;
import com.oakebase.shared.Code;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record CreateAccountRequest(
        @NotNull UUID organizationId,
        @NotNull Code code,
        @NotBlank @Size(max = 200) String name,
        @NotNull AccountType accountType,
        /* Omit to take the type's default side; set it for a contra account. */
        NormalBalance normalBalance,
        UUID parentId,
        Boolean postable,
        AccountRole role) {

        /* A leaf by default — most accounts are postable; a heading opts out. */
    public boolean postableOrDefault() {
        return postable == null || postable;
    }
}
