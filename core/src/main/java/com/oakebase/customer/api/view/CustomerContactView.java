package com.oakebase.customer.api.view;

import org.jspecify.annotations.Nullable;
import java.util.UUID;

public record CustomerContactView(
        UUID id,
        UUID customerId,
        String name,
        @Nullable String designation,
        @Nullable String phone,
        @Nullable String email,
        boolean primary,
        long version) {
}
