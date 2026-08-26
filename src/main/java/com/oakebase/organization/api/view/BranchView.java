package com.oakebase.organization.api.view;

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
        String phone,
        String email,
        LifecycleStatus status,
        long version) {
}
