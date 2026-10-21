package com.oakebase.accounting.api.view;

import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.shared.LifecycleStatus;
import org.jspecify.annotations.Nullable;

import java.util.UUID;

/**
 * A posting rule (core plan 43, X1): for {@code role}, in the situation the non-null fields describe, post to
 * {@code accountId}. A null condition means "any".
 */
public record PostingRuleView(
        UUID id,
        UUID organizationId,
        AccountRole role,
        @Nullable UUID locationId,
        @Nullable UUID orgUnitId,
        @Nullable UUID productCategoryId,
        @Nullable String paymentMethod,
        @Nullable String reasonCode,
        UUID accountId,
        LifecycleStatus status,
        long version) {
}
