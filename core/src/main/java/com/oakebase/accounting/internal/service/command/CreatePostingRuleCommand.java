package com.oakebase.accounting.internal.service.command;

import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.type.PostingContext;

import java.util.UUID;

/** Create a posting rule: for {@code role}, in the situation {@code conditions} names, post to {@code accountId}. */
public record CreatePostingRuleCommand(
        UUID organizationId,
        AccountRole role,
        PostingContext conditions,
        UUID accountId) {
}
