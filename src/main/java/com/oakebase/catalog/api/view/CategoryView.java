package com.oakebase.catalog.api.view;

import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;

import java.util.UUID;

public record CategoryView(
        UUID id,
        UUID organizationId,
        Code code,
        String name,
        String description,
        LifecycleStatus status,
        long version) {
}
