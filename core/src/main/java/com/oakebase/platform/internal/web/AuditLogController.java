package com.oakebase.platform.internal.web;

import org.jspecify.annotations.Nullable;
import com.oakebase.platform.internal.service.AuditLogQuery;
import com.oakebase.platform.internal.web.view.AuditEntryView;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Reads {@code platform.audit_log}. Super admin only — see {@link AuditLogQuery} for why that is
 * the whole authorization rule, and why there is no scope to filter by.
 */
@RestController
@RequestMapping("/api/v1/audit-log")
class AuditLogController {

    private final AuditLogQuery query;

    AuditLogController(AuditLogQuery query) {
        this.query = query;
    }

    @GetMapping
    Page list(@RequestParam(required = false) UUID cursor,
              @RequestParam(defaultValue = "50") int limit,
              @RequestParam(required = false) UUID actorId,
              @RequestParam(required = false) String entityType,
              @RequestParam(required = false) UUID entityId) {

        AuditLogQuery.Page page = query.page(cursor, limit, actorId, entityType, entityId);
        return new Page(page.entries(), page.nextCursor());
    }

    record Page(List<AuditEntryView> entries, @Nullable UUID nextCursor) {
    }
}
