package com.oakebase.catalog.api.view;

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
        UUID inputAccountId,
        UUID outputAccountId,
        LifecycleStatus status,
        long version) {
}
