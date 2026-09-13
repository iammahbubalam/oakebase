package com.oakebase.customer.internal.service.command;

import com.oakebase.customer.api.type.InteractionType;

import java.time.Instant;

public record UpdateCustomerInteractionCommand(
        InteractionType interactionType,
        Instant occurredAt,
        String notes) {
}
