package com.oakebase.customer.internal.web.request;

import com.oakebase.customer.api.type.InteractionType;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;

public record UpdateCustomerInteractionRequest(
        @NotNull InteractionType interactionType,
        @NotNull Instant occurredAt,
        String notes) {
}
