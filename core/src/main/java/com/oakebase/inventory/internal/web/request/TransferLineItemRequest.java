package com.oakebase.inventory.internal.web.request;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * One product on a new transfer.
 *
 * @param batchId optional on a request (the sender chooses); a batch-tracked product sent without one
 *                is refused
 * @param quantity in the product's base unit
 */
public record TransferLineItemRequest(
        @NotNull UUID productId,
        UUID batchId,
        @NotNull @Positive @Digits(integer = 13, fraction = 6) BigDecimal quantity) {
}
