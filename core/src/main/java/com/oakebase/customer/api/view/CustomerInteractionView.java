package com.oakebase.customer.api.view;

import org.jspecify.annotations.Nullable;
import com.oakebase.customer.api.type.InteractionType;

import java.time.Instant;
import java.util.UUID;

public record CustomerInteractionView(
        UUID id,
        UUID customerId,
        InteractionType interactionType,
        Instant occurredAt,
        @Nullable String notes,
        long version) {
}
