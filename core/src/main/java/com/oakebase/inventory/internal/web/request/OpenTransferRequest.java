package com.oakebase.inventory.internal.web.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Start a transfer. {@code mode} {@code REQUEST}: the receiver asks, nothing moves until the sender
 * dispatches. {@code SEND}: the sender puts it on the road now; the receiver still confirms arrival.
 * {@code occurredAt} is not defaulted here — see {@link AdjustStockRequest}.
 */
public record OpenTransferRequest(
        @NotNull Mode mode,
        @NotNull UUID fromLocationId,
        @NotNull UUID toLocationId,
        Instant occurredAt,
        @Size(max = 500) String memo,
        @NotEmpty @Size(max = 200) @Valid List<TransferLineItemRequest> lines) {

    public enum Mode { REQUEST, SEND }

}
