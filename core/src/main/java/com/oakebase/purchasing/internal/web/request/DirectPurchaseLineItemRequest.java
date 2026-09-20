package com.oakebase.purchasing.internal.web.request;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

public record DirectPurchaseLineItemRequest(
        @NotNull UUID productId,
        @NotNull UUID uomId,
        @NotNull @Positive @Digits(integer = 13, fraction = 6) BigDecimal quantity,
        @NotNull @Positive @Digits(integer = 15, fraction = 4) BigDecimal unitCost,
        @Size(max = 60) String batchNo,
        LocalDate manufacturedOn,
        LocalDate expiresOn) {
}
