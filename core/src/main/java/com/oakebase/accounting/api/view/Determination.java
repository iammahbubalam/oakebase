package com.oakebase.accounting.api.view;

import org.jspecify.annotations.Nullable;

import java.util.UUID;

/**
 * Which account a posting uses, and why (core plan 43, X1).
 *
 * @param accountId   the account to post to
 * @param ruleId      the posting rule that chose it, or {@code null} when none matched and the account mapped to the
 *                    role was used - the value stamped on the journal line so it can say why it posted where it did
 * @param explanation one sentence a screen can show
 */
public record Determination(UUID accountId, @Nullable UUID ruleId, String explanation) {
}
