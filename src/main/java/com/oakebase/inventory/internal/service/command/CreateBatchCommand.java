package com.oakebase.inventory.internal.service.command;

import java.time.LocalDate;
import java.util.UUID;

public record CreateBatchCommand(
        UUID productId,
        String batchNo,
        LocalDate manufacturedOn,
        LocalDate expiresOn) {
}
