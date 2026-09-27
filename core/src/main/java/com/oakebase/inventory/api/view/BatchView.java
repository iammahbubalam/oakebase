package com.oakebase.inventory.api.view;

import org.jspecify.annotations.Nullable;
import com.oakebase.inventory.api.type.BatchStatus;

import java.time.LocalDate;
import java.util.UUID;

public record BatchView(
        UUID id,
        UUID productId,
        String batchNo,
        @Nullable LocalDate manufacturedOn,
        @Nullable LocalDate expiresOn,
        BatchStatus status,
        long version) {
}
