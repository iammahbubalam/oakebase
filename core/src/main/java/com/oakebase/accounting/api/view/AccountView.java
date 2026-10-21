package com.oakebase.accounting.api.view;

import org.jspecify.annotations.Nullable;
import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.type.AccountType;
import com.oakebase.accounting.api.type.NormalBalance;
import com.oakebase.accounting.api.type.PostingRestriction;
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
        /* {@code null} for a top-level heading. */
        @Nullable UUID parentId,
        boolean postable,
        /* {@code null} for an ordinary account. */
        @Nullable AccountRole role,
        /* {@code SYSTEM_ONLY} for a control account: a manual journal cannot post to it (core plan 43, X0). */
        PostingRestriction postingRestriction,
        LifecycleStatus status,
        long version) {
}
