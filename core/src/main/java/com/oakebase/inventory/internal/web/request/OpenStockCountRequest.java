package com.oakebase.inventory.internal.web.request;

import com.oakebase.inventory.internal.service.command.OpenStockCountCommand.Prefill;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * @param countedAt when the shelf was looked at; now when absent. A business date: a count entered the next morning says when it was counted.
 * @param prefill   {@code ALL_STOCKED} lists every product the books hold here, uncounted; {@code NONE} (default) starts empty
 */
public record OpenStockCountRequest(
        @NotNull UUID locationId,
        Instant countedAt,
        @Size(max = 500) String memo,
        Prefill prefill,
        @Valid @Size(max = 2000) List<StockCountLineRequest> lines) {
}
