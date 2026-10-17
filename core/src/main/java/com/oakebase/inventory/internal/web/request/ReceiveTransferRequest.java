package com.oakebase.inventory.internal.web.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

/**
 * What the receiver counted. Omit {@code lines} when everything dispatched arrived in full; otherwise
 * list every dispatched line exactly once — a quantity below what was sent is a shortage, written off
 * from transit.
 */
public record ReceiveTransferRequest(
        Instant occurredAt,
        @Size(max = 200) List<@Valid ReceiveLineItemRequest> lines) {

}
