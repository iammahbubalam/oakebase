package com.oakebase.inventory.internal.service.command;

import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** What the sender really puts on the road; a requested line with no entry sends nothing. */
public record DispatchTransferCommand(@Nullable Instant occurredAt, List<Line> lines) {

    /** Several entries with one {@code lineNo} send that line from several batches. */
    public record Line(int lineNo, @Nullable UUID batchId, BigDecimal quantity) {
    }
}
