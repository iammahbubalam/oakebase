package com.oakebase.inventory.internal.service.command;

import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** What the receiver counted. No lines at all means everything dispatched arrived in full. */
public record ReceiveTransferCommand(@Nullable Instant occurredAt, @Nullable List<Line> lines) {

    public record Line(int lineNo, BigDecimal quantity) {
    }
}
