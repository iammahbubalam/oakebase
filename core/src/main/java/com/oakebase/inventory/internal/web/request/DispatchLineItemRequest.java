package com.oakebase.inventory.internal.web.request;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.util.UUID;

/** What the sender puts on one requested line, from which batch; several entries per line split it across batches. */
public record DispatchLineItemRequest(
        @NotNull @Positive Integer lineNo,
        UUID batchId,
        @NotNull @Positive @Digits(integer = 13, fraction = 6) BigDecimal quantity) {
}
