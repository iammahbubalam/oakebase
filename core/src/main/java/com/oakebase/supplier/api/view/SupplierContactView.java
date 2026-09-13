package com.oakebase.supplier.api.view;

import java.util.UUID;

public record SupplierContactView(
        UUID id,
        UUID supplierId,
        String name,
        String designation,
        String phone,
        String email,
        boolean primary,
        long version) {
}
