package com.oakebase.platform.api.jdbc;

import com.oakebase.platform.api.web.Cursor;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * One page of a document table's ids, newest first by {@code (occurred_at, id)} — the shared shape
 * of every document list (core plan 18e: deliveries, invoices, receipts, payments…).
 *
 * <p>The SQL is assembled from the filters actually given, so an absent filter adds nothing to the
 * query: no {@code ? IS NULL OR} (which Postgres cannot type for a null timestamp, and which hides
 * the predicate from the index), and the plan is the one the index was built for. Values are always
 * bound; table and column names come from the calling module's code, never from a request, and are
 * checked against a plain-identifier pattern anyway.
 *
 * <p>Ids only: the caller loads the documents (with their lines) in one query and keeps this order.
 * The cursor is the caller's to encode — {@link #next} gives it the keys of the last row kept.
 */
public final class DocumentKeyset {

    private static final Pattern IDENTIFIER = Pattern.compile("^[a-z_]+(\\.[a-z_]+)?$");

    private DocumentKeyset() {
    }

    /** One row of the page: the id to load, and the time it sorts by. */
    public record Row(UUID id, Instant occurredAt) {
    }

    /**
     * One {@code AND} term of the page query, with its bound value. A {@code null} value means "not
     * filtered" and adds nothing to the SQL.
     */
    public record Condition(String sql, @Nullable Object value) {
    }

    /**
     * Equality filters, as {@code column, value} pairs: {@code column = ?} for each non-null value.
     */
    public static List<Condition> filters(Object... columnValuePairs) {
        List<Condition> conditions = new ArrayList<>();
        for (int i = 0; i < columnValuePairs.length; i += 2) {
            conditions.add(new Condition(identifier((String) columnValuePairs[i]) + " = ?", columnValuePairs[i + 1]));
        }
        return conditions;
    }

    /**
     * A membership filter: {@code id IN (<subquery>)}, the subquery taking the value as its one
     * parameter — e.g. "entries with a line on this account". The subquery is the calling module's
     * own SQL over its own tables, never a request's.
     */
    public static Condition idIn(String subquery, @Nullable Object value) {
        return new Condition("id IN (" + subquery + ")", value);
    }

    /**
     * @param after the last row of the previous page, or {@code null} for the first page
     * @param limit rows wanted; {@code limit + 1} are fetched so the extra one proves a next page
     */
    public static List<Row> page(JdbcTemplate jdbc, String table, UUID organizationId,
                                 List<Condition> conditions, @Nullable Instant from, @Nullable Instant to,
                                 @Nullable Row after, int limit) {
        identifier(table);
        StringBuilder sql = new StringBuilder("SELECT id, occurred_at FROM ").append(table)
                .append(" WHERE organization_id = ?");
        List<Object> args = new ArrayList<>(List.of(organizationId));
        for (Condition condition : conditions) {
            if (condition.value() != null) {
                sql.append(" AND ").append(condition.sql());
                args.add(condition.value());
            }
        }
        if (from != null) {
            sql.append(" AND occurred_at >= ?");
            args.add(Timestamp.from(from));
        }
        if (to != null) {
            sql.append(" AND occurred_at <= ?");
            args.add(Timestamp.from(to));
        }
        if (after != null) {
            sql.append(" AND (occurred_at, id) < (?, ?)");
            args.add(Timestamp.from(after.occurredAt()));
            args.add(after.id());
        }
        sql.append(" ORDER BY occurred_at DESC, id DESC LIMIT ?");
        args.add(limit + 1);
        return jdbc.query(sql.toString(), (rs, _) -> new Row(rs.getObject("id", UUID.class),
                rs.getTimestamp("occurred_at").toInstant()), args.toArray());
    }

    /** The row a cursor carries, or {@code null} for the first page; a bad cursor is {@code INVALID_CURSOR}. */
    public static @Nullable Row after(@Nullable String cursor, String tag) {
        List<String> keys = Cursor.decode(cursor, tag, 2);
        return keys == null ? null : new Row(Cursor.uuid(keys.get(1)), Cursor.instant(keys.get(0)));
    }

    /** The cursor for the page after {@code last}. */
    public static String next(String tag, Row last) {
        return Cursor.encode(tag, last.occurredAt(), last.id());
    }

    private static String identifier(String name) {
        if (!IDENTIFIER.matcher(name).matches()) {
            throw new IllegalArgumentException("not a plain SQL identifier: " + name);
        }
        return name;
    }
}
