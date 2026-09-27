package com.oakebase.organization.api.view;

import org.jspecify.annotations.Nullable;
import com.oakebase.shared.Address;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;

import java.util.UUID;

public record BranchView(
        UUID id,
        UUID organizationId,
        Code code,
        String name,
        Address address,
        @Nullable String phone,
        @Nullable String email,
        LifecycleStatus status,
        long version) {
}
