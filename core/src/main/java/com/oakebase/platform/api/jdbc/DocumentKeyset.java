package com.oakebase.platform.api.jdbc;

import com.oakebase.platform.api.web.Cursor;
import com.oakebase.platform.api.web.SearchText;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.UnaryOperator;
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

    /** {@code base} followed by {@code more}, as one list for {@link #page}. */
    public static List<Condition> and(List<Condition> base, Condition... more) {
        List<Condition> all = new ArrayList<>(base);
        all.addAll(List.of(more));
        return all;
    }

    /** One value bound to several {@code ?} of a single condition (see {@link #containing}). */
    public record Repeated(Object value, int times) {
    }

    /**
     * A list's {@code ?q=} on its document number (core plan 34): the number <em>contains</em> the text, case-insensitive.
     * With several columns (a supplier invoice has its own number and the supplier's), any one may match.
     *
     * <p>Each column is written as {@code lower(<column>)} - exactly the expression of its trigram index (V19) - and the
     * text is lower-cased and escaped by {@link SearchText}, so a {@code %}, {@code _} or {@code \} someone types
     * matches itself. Blank or absent text is "not filtered": the condition carries a {@code null} value and adds
     * nothing to the SQL. Narrows the list only - the place and permission conditions still apply.
     *
     * @param columns identifiers fixed by the calling module, never a request's text
     */
    public static Condition containing(@Nullable String q, String... columns) {
        String search = SearchText.normalize(q);
        StringBuilder sql = new StringBuilder("(");
        for (int i = 0; i < columns.length; i++) {
            sql.append(i == 0 ? "" : " OR ").append("lower(").append(identifier(columns[i])).append(") LIKE ? ESCAPE '\\'");
        }
        sql.append(')');
        return new Condition(sql.toString(), search == null ? null : new Repeated(SearchText.contains(search), columns.length));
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
     * A list confined by place (core plan 25): the documents at the places the caller may read, at the one
     * location asked for, and/or stamped with an org unit of the asked-for set - the three together.
     *
     * @param reachable  the location ids the caller may read, or {@code null} for every location of the
     *                   organization (a grant at the organization, or a super admin)
     * @param locationId the one location asked for, or {@code null}
     * @param orgUnits   the org units whose stamped documents are wanted - the unit asked for and everything
     *                   beneath it - or {@code null} for no org-unit filter; an empty set matches nothing
     * @return the conditions, or empty when <em>nothing can match</em>: the caller reaches no location, or asked
     *         for a location outside its reach. The caller answers that with an empty page, the same as "none
     *         yet", so a page never says whether a forbidden location exists (rule 16).
     */
    public static Optional<List<Condition>> places(@Nullable Set<UUID> reachable, @Nullable UUID locationId,
                                                   @Nullable Set<UUID> orgUnits) {
        if (reachable != null && (reachable.isEmpty() || (locationId != null && !reachable.contains(locationId)))) {
            return Optional.empty();
        }
        List<Condition> conditions = new ArrayList<>();
        if (locationId != null) {
            conditions.add(new Condition("location_id = ?", locationId));
        } else if (reachable != null) {
            conditions.add(new Condition("location_id = ANY(?)", reachable.toArray(UUID[]::new)));
        }
        if (orgUnits != null) {
            conditions.add(new Condition("org_unit_id = ANY(?)", orgUnits.toArray(UUID[]::new)));
        }
        return Optional.of(conditions);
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
                if (condition.value() instanceof Repeated repeated) {
                    for (int i = 0; i < repeated.times(); i++) {
                        args.add(repeated.value());
                    }
                } else {
                    args.add(condition.value());
                }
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

    /** Rows read per round trip while filling a page that a ledger-computed filter thins out. */
    public static final int FILL_CHUNK = 200;
    /** Most documents one request will scan looking for matches before it hands back what it has. */
    public static final int FILL_SCAN_CAP = 2_000;

    /**
     * A page and the cursor for the one after it.
     *
     * @param nextCursor {@code null} only when the whole history has been read. A page shorter than
     *                   requested with a non-null cursor means "the scan cap was reached; ask again".
     */
    public record Filtered(List<Row> rows, @Nullable String nextCursor) {
    }

    /**
     * A page of rows that {@code keep} approves, for filters only another module's data can answer
     * (a document's payment status lives in the ledger, not in its own table — rules 1 and 4).
     *
     * <p>Reads {@link #FILL_CHUNK} rows at a time in the usual order, asks {@code keep} which of
     * them stay, and repeats until {@code size} are kept and one more proves there is a next page,
     * the history ends, or {@link #FILL_SCAN_CAP} documents have been read. At the cap it returns
     * what it has with a cursor at the last row <em>scanned</em>, so the client simply asks again;
     * the cursor contract is unchanged. {@code keep} must return a subset of its input, in order.
     */
    public static Filtered pageKeeping(JdbcTemplate jdbc, String table, UUID organizationId,
                                       List<Condition> conditions, @Nullable Instant from, @Nullable Instant to,
                                       @Nullable String cursor, String tag, int size,
                                       UnaryOperator<List<Row>> keep) {
        Row after = after(cursor, tag);
        List<Row> kept = new ArrayList<>();
        int scanned = 0;
        while (true) {
            List<Row> fetched = page(jdbc, table, organizationId, conditions, from, to, after, FILL_CHUNK);
            boolean more = fetched.size() > FILL_CHUNK;
            List<Row> chunk = more ? fetched.subList(0, FILL_CHUNK) : fetched;
            for (Row row : keep.apply(chunk)) {
                kept.add(row);
                if (kept.size() > size) {
                    // One past the page: there is certainly a next page, and it starts after the
                    // last row returned (the extra row is read again then).
                    return new Filtered(kept.subList(0, size), next(tag, kept.get(size - 1)));
                }
            }
            if (!more) {
                return new Filtered(kept, null);
            }
            after = chunk.getLast();
            scanned += chunk.size();
            if (scanned >= FILL_SCAN_CAP) {
                return new Filtered(kept, next(tag, after));
            }
        }
    }

    private static String identifier(String name) {
        if (!IDENTIFIER.matcher(name).matches()) {
            throw new IllegalArgumentException("not a plain SQL identifier: " + name);
        }
        return name;
    }
}
