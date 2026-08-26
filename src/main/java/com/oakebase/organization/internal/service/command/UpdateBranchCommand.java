package com.oakebase.organization.internal.service;

import com.oakebase.shared.Address;

/** Code and owning organization are absent — a branch never moves between organizations. */
public record UpdateBranchCommand(
        String name,
        Address address,
        String phone,
        String email) {
}
