package com.oakebase.inventory.api.view;

import com.oakebase.inventory.api.type.StockTransferStatus;
import com.oakebase.organization.api.view.LocationRef;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A stock transfer document (core plan 23c). {@code initiatedBy} says which end started it:
 * {@code TO} the receiver asked for the stock, {@code FROM} the sender pushed it.
 */
public record StockTransferView(
        UUID id,
        UUID organizationId,
        String transferNo,
        StockTransferStatus status,
        LocationRef from,
        LocationRef to,
        String initiatedBy,
        Instant occurredAt,
        @Nullable Instant dispatchedAt,
        @Nullable UUID dispatchedBy,
        @Nullable Instant receivedAt,
        @Nullable UUID receivedBy,
        @Nullable String memo,
        Instant createdAt,
        long version,
        List<StockTransferLineView> lines) {
}
