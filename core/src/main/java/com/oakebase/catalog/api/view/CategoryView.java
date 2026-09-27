package com.oakebase.catalog.api.view;

import org.jspecify.annotations.Nullable;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;

import java.util.UUID;

public record CategoryView(
        UUID id,
        UUID organizationId,
        Code code,
        String name,
        @Nullable String description,
        LifecycleStatus status,
        long version) {
}
