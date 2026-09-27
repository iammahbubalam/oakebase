package com.oakebase.platform.internal.service;

import com.oakebase.platform.api.web.CursorPage;
import com.oakebase.platform.api.web.Cursor;
import org.jspecify.annotations.Nullable;
import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.security.AuthorizationService;
import com.oakebase.platform.internal.web.view.AuditEntryView;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;

/**
 * Reads the audit log. Nothing writes through here — {@code AuditLogWriter} owns that, and this
 * class never touches the same table for anything but {@code SELECT}.
 *
 * <p><strong>Super admin only, unscoped.</strong> Not a new permission: this mirrors how
 * {@code OrganizationService.create} already gates a global action, and it means one boolean check
 * rather than a scope comparison to get subtly wrong on a security-sensitive read path. The
 * deployment is single-tenant, so "who may see everyone's audit trail" has one honest answer —
 * the owner — rather than a per-organization one to design and then defend.
 */
@Service
public class AuditLogQuery {


    private static final RowMapper<AuditEntryView> ROW_MAPPER = AuditLogQuery::mapRow;

    // Every predicate is `(? IS NULL OR column = ?)`, so one statement serves every combination of
    // filters — no StringBuilder assembling SQL from parts, which is both a needless abstraction
    // for a five-column filter and the shape injection bugs come from. The explicit casts exist
    // because Postgres cannot infer a bind parameter's type from `IS NULL` alone.
    //
    // Deliberately not indexed for every combination: this is a super-admin-only admin tool, not a
    // hot path, and the existing entity/actor indexes from V1 already serve the common single-filter
    // cases. `id` is UUIDv7 — time-ordered — so "newest first, keyed by id" needs no new index.
    private static final String PAGE_SQL = """
            SELECT id, occurred_at, actor_id, action, entity_type, entity_id, branch_id,
                   correlation_id, reason
            FROM platform.audit_log
            WHERE (CAST(? AS uuid) IS NULL OR id < CAST(? AS uuid))
              AND (CAST(? AS uuid) IS NULL OR actor_id = CAST(? AS uuid))
              AND (CAST(? AS varchar) IS NULL OR entity_type = CAST(? AS varchar))
              AND (CAST(? AS uuid) IS NULL OR entity_id = CAST(? AS uuid))
            ORDER BY id DESC
            LIMIT ?
            """;

    private final JdbcTemplate jdbc;
    private final AuthorizationService authorization;

    AuditLogQuery(JdbcTemplate jdbc, AuthorizationService authorization) {
        this.jdbc = jdbc;
        this.authorization = authorization;
    }

    /**
     * One page, newest first.
     *
     * @param cursor     the previous page's {@code nextCursor}, or {@code null} for the first page
     * @param limit      default 50, capped at 200 — the shared {@link Cursor} rule
     * @param actorId    optional filter
     * @param entityType optional filter
     * @param entityId   optional filter
     */
    @Transactional(readOnly = true)
    public CursorPage<AuditEntryView> page(String cursor, int limit, UUID actorId, String entityType,
                                           UUID entityId) {
        if (!authorization.current().superAdmin()) {
            throw new DomainException(CommonError.FORBIDDEN, "Only a super admin may read the audit log.");
        }

        int capped = Cursor.limit(limit);
        List<String> after = Cursor.decode(cursor, "audit-log", 1);
        UUID afterId = after == null ? null : Cursor.uuid(after.get(0));

        // Fetch one extra row: its presence, not a second COUNT query, is what says whether a next
        // page exists.
        List<AuditEntryView> fetched = jdbc.query(PAGE_SQL, ROW_MAPPER,
                afterId, afterId, actorId, actorId, entityType, entityType, entityId, entityId,
                capped + 1);

        return CursorPage.of(fetched, capped, entry -> entry, last -> Cursor.encode("audit-log", last.id()));
    }

    private static AuditEntryView mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new AuditEntryView(
                rs.getObject("id", UUID.class),
                // rs.getObject(col, Instant.class) is not implemented by pgjdbc for timestamptz —
                // getTimestamp().toInstant() is the driver-supported path.
                rs.getTimestamp("occurred_at").toInstant(),
                rs.getObject("actor_id", UUID.class),
                rs.getString("action"),
                rs.getString("entity_type"),
                rs.getObject("entity_id", UUID.class),
                rs.getObject("branch_id", UUID.class),
                rs.getString("correlation_id"),
                rs.getString("reason"));
    }
}
