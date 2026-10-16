package com.oakebase.inventory.internal.web.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

/**
 * What the sender really sends. A requested line with no entry sends nothing; several entries with
 * the same {@code lineNo} send it from several batches. Never more than was asked for, per line.
 */
public record DispatchTransferRequest(
        Instant occurredAt,
        @NotEmpty @Size(max = 200) @Valid List<DispatchLineItemRequest> lines) {

}
