package com.oakebase.customer.api.view;

import com.oakebase.customer.api.type.InteractionType;

import java.time.Instant;
import java.util.UUID;

public record CustomerInteractionView(
        UUID id,
        UUID customerId,
        InteractionType interactionType,
        Instant occurredAt,
        String notes,
        long version) {
}
