package com.oakebase.inventory.api.view;

import com.oakebase.inventory.api.type.BatchStatus;

import java.time.LocalDate;
import java.util.UUID;

public record BatchView(
        UUID id,
        UUID productId,
        String batchNo,
        LocalDate manufacturedOn,
        LocalDate expiresOn,
        BatchStatus status,
        long version) {
}
