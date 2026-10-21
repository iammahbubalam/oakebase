package com.oakebase.accounting.internal.web.request;

import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.api.type.PostingContext;
import com.oakebase.accounting.internal.service.command.CreatePostingRuleCommand;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/**
 * A posting rule: for {@code role}, in the situation the conditions describe, post to {@code accountId}. At least one
 * condition is required; a condition left out means "any".
 */
public record CreatePostingRuleRequest(
        @NotNull UUID organizationId,
        @NotNull AccountRole role,
        UUID locationId,
        UUID orgUnitId,
        UUID productCategoryId,
        /* The upper-case code of a payment method, such as CASH or MOBILE_BANKING. */
        @Size(max = 40) String paymentMethod,
        /* The upper-case code of a stock adjustment reason, such as RECOUNT or DAMAGE. */
        @Size(max = 40) String reasonCode,
        @NotNull UUID accountId) {

    public CreatePostingRuleCommand toCommand() {
        return new CreatePostingRuleCommand(organizationId, role,
                new PostingContext(locationId, orgUnitId, productCategoryId, paymentMethod, reasonCode), accountId);
    }
}
