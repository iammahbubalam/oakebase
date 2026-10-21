package com.oakebase.accounting.api.view;

import org.jspecify.annotations.Nullable;

import java.util.UUID;

/**
 * "Where would this post, and why?" - the answer of {@code GET /posting/resolve} (core plan 43, X1).
 *
 * @param ruleId {@code null} when no rule matched and the account mapped to the role was used
 */
public record PostingResolutionView(
        UUID accountId,
        String accountCode,
        String accountName,
        @Nullable UUID ruleId,
        String explanation) {
}
