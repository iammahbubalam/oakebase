package com.oakebase.catalog.api.view;

import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;

import java.util.UUID;

public record UomView(
        UUID id,
        Code code,
        String name,
        LifecycleStatus status,
        long version) {
}
