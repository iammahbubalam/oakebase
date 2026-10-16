package com.oakebase.inventory.api.view;

import com.oakebase.inventory.api.type.StockCountStatus;
import com.oakebase.organization.api.view.LocationRef;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A stock count (core plan 28). {@code occurredAt} is when the shelf was looked at; {@code bookQuantityVisible} says
 * whether this caller was allowed the book figures on the lines (see {@link StockCountLineView}). A list returns the
 * header and {@code lineCount} only - {@code lines} is empty; fetch one count for its sheet.
 */
public record StockCountView(
        UUID id,
        UUID organizationId,
        String countNo,
        LocationRef location,
        @Nullable UUID orgUnitId,
        StockCountStatus status,
        Instant occurredAt,
        @Nullable String memo,
        @Nullable Instant postedAt,
        @Nullable UUID postedBy,
        boolean bookQuantityVisible,
        long version,
        int lineCount,
        List<StockCountLineView> lines) {
}
