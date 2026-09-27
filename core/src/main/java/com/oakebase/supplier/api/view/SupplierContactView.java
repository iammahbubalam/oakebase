package com.oakebase.supplier.api.view;

import org.jspecify.annotations.Nullable;
import java.util.UUID;

public record SupplierContactView(
        UUID id,
        UUID supplierId,
        String name,
        @Nullable String designation,
        @Nullable String phone,
        @Nullable String email,
        boolean primary,
        long version) {
}
