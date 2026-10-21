package com.oakebase.accounting.internal.web.request;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/** Only the account can change: a different situation or role is a different rule. */
public record UpdatePostingRuleRequest(@NotNull UUID accountId) {
}
