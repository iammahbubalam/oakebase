package com.oakebase.inventory.internal.web.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

/**
 * The whole sheet as it should now be: a full replacement, like every PUT.
 *
 * @param countedAt when the shelf was actually looked at, if that is not the date the count was opened with
 */
public record ReplaceStockCountLinesRequest(@NotNull @Size(max = 2000) List<@Valid StockCountLineRequest> lines,
                                            Instant countedAt) {
}
