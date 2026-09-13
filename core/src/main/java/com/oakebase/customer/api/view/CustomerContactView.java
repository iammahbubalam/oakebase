package com.oakebase.customer.api.view;

import java.util.UUID;

public record CustomerContactView(
        UUID id,
        UUID customerId,
        String name,
        String designation,
        String phone,
        String email,
        boolean primary,
        long version) {
}
