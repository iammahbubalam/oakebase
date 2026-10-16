package com.oakebase.inventory.internal.service.command;

import com.oakebase.inventory.api.type.AdjustmentReason;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Opens a stock count. {@code prefill} puts every product the books hold at the location on the sheet, uncounted;
 * {@code lines} are then merged over it (a line for an item already on the sheet fills it in).
 */
public record OpenStockCountCommand(UUID locationId, @Nullable Instant countedAt, @Nullable String memo,
                                    Prefill prefill, List<Line> lines) {

    public enum Prefill { NONE, ALL_STOCKED }

    public record Line(UUID productId, @Nullable UUID batchId, @Nullable BigDecimal countedQuantity,
                       @Nullable BigDecimal unitCost, @Nullable AdjustmentReason reason) {
    }
}
