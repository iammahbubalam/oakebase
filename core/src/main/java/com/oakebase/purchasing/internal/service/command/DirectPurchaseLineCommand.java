package com.oakebase.purchasing.internal.service.command;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

public record DirectPurchaseLineCommand(
        UUID productId, UUID uomId, BigDecimal quantity, BigDecimal unitCost,
        String batchNo, LocalDate manufacturedOn, LocalDate expiresOn) {
}
