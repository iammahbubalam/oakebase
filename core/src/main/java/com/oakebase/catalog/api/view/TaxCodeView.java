package com.oakebase.catalog.api.view;

import org.jspecify.annotations.Nullable;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;

import java.math.BigDecimal;
import java.util.UUID;

public record TaxCodeView(
        UUID id,
        Code code,
        String name,
        BigDecimal rate,
        boolean priceInclusive,
        @Nullable UUID inputAccountId,
        @Nullable UUID outputAccountId,
        LifecycleStatus status,
        long version) {
}
