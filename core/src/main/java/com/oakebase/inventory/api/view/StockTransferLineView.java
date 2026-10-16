package com.oakebase.inventory.api.view;

import com.oakebase.shared.Code;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * One line of a transfer, all quantities in the product's base unit. {@code dispatchedQuantity} and
 * {@code receivedQuantity} are empty until those steps have happened; {@code shortageQuantity} is what
 * was dispatched but not received, zero until both have.
 */
public record StockTransferLineView(
        int lineNo,
        UUID productId,
        Code productCode,
        String productName,
        /* {@code null} for an untracked product. */
        @Nullable UUID batchId,
        BigDecimal requestedQuantity,
        @Nullable BigDecimal dispatchedQuantity,
        @Nullable BigDecimal receivedQuantity,
        BigDecimal shortageQuantity,
        @Nullable BigDecimal unitCost) {
}
