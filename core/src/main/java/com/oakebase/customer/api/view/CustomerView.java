package com.oakebase.customer.api.view;

import org.jspecify.annotations.Nullable;
import com.oakebase.customer.api.type.CustomerSource;
import com.oakebase.customer.api.type.CustomerStage;
import com.oakebase.customer.api.type.PriceCategory;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record CustomerView(
        UUID id,
        UUID organizationId,
        Code code,
        String name,
        @Nullable String legalName,
        @Nullable String bin,
        CustomerStage stage,
        @Nullable Instant convertedAt,
        CustomerSource source,
        @Nullable String externalReference,
        @Nullable String category,
        @Nullable String phone,
        @Nullable PriceCategory priceCategory,
        @Nullable UUID assignedTo,
        @Nullable BigDecimal creditLimit,
        @Nullable Integer paymentTermsDays,
        @Nullable String notes,
        LifecycleStatus status,
        long version) {
}
