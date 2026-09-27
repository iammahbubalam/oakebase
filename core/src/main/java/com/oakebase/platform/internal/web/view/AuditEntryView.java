package com.oakebase.platform.internal.web.view;

import org.jspecify.annotations.Nullable;
import java.time.Instant;
import java.util.UUID;

/**
 * One row of {@code platform.audit_log}, as read back through the HTTP API.
 *
 * <p>Deliberately narrower than the table. {@code before_state} and {@code after_state} are
 * excluded: this is a listing, not a per-record detail view, and what a module chose to put in
 * those columns is its own business — a future {@code GET /api/v1/audit-log/{id}} can return them
 * when there is a use for it. Excluding them here also keeps a page of fifty entries small,
 * whatever any one module wrote into its {@code jsonb} columns.
 */
public record AuditEntryView(
        UUID id,
        Instant occurredAt,
        @Nullable UUID actorId,
        String action,
        String entityType,
        @Nullable UUID entityId,
        @Nullable UUID branchId,
        @Nullable String correlationId,
        @Nullable String reason) {
}
