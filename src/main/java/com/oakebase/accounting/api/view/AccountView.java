package com.oakebase.accounting.api.view;

import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.type.AccountType;
import com.oakebase.accounting.api.type.NormalBalance;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;

import java.util.UUID;

public record AccountView(
        UUID id,
        UUID organizationId,
        Code code,
        String name,
        AccountType accountType,
        NormalBalance normalBalance,
        /** {@code null} for a top-level heading. */
        UUID parentId,
        boolean postable,
        /** {@code null} for an ordinary account. */
        AccountRole role,
        LifecycleStatus status,
        long version) {
}
