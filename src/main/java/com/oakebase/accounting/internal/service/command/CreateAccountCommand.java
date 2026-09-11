package com.oakebase.accounting.internal.service.command;

import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.type.AccountType;
import com.oakebase.accounting.api.type.NormalBalance;
import com.oakebase.shared.Code;

import java.util.UUID;

/**
 * @param normalBalance {@code null} takes {@code accountType}'s default side; a value is honoured
 *                      as given, for a contra account.
 * @param parentId      {@code null} for a top-level heading.
 * @param role          {@code null} for an ordinary account.
 */
public record CreateAccountCommand(
        UUID organizationId,
        Code code,
        String name,
        AccountType accountType,
        NormalBalance normalBalance,
        UUID parentId,
        boolean postable,
        AccountRole role) {
}
