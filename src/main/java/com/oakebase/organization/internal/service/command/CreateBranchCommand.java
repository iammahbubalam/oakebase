package com.oakebase.organization.internal.service.command;

import com.oakebase.shared.Address;
import com.oakebase.shared.Code;

import java.util.UUID;

public record CreateBranchCommand(
        UUID organizationId,
        Code code,
        String name,
        Address address,
        String phone,
        String email) {
}
