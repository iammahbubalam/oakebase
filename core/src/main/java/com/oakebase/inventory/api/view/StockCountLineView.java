package com.oakebase.inventory.api.view;

import com.oakebase.inventory.api.type.AdjustmentReason;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * One line of a stock count. {@code expectedQuantity}, {@code variance} and {@code varianceValue} are the <em>book</em>
 * figures: they are {@code null} for a caller who may not see them (a blind count). While the count is a draft they are
 * replayed from the stock ledger as of the count's {@code occurredAt}; once posted they are the frozen figures that were booked.
 *
 * @param countedQuantity {@code null} = not counted yet (skipped at post); {@code 0} = counted, none found
 */
public record StockCountLineView(
        UUID id,
        int lineNo,
        UUID productId,
        String productCode,
        String productName,
        UUID batchId,
        @Nullable BigDecimal countedQuantity,
        @Nullable BigDecimal unitCost,
        @Nullable AdjustmentReason reason,
        @Nullable BigDecimal expectedQuantity,
        @Nullable BigDecimal variance,
        @Nullable BigDecimal varianceValue) {
}
