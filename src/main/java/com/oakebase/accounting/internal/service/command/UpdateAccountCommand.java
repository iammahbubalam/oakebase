package com.oakebase.accounting.internal.service.command;

import com.oakebase.accounting.api.type.AccountRole;

import java.util.UUID;

/** Code, organization, type and normal balance are absent — none of them change after creation. */
public record UpdateAccountCommand(
        String name,
        UUID parentId,
        boolean postable,
        AccountRole role) {
}
