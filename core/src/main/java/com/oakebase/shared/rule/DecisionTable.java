package com.oakebase.shared.rule;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * A decision table: rows of conditions on named context fields, each with an outcome; given a context, the <em>most
 * specific</em> matching row wins (architecture 04, E4). One matcher for every "which one applies here" question - which
 * account a posting uses, and later which approval, which dimension rule, which price.
 *
 * <p><strong>Conditions</strong> are equalities: the context's value for a field must equal the row's. A field a row does
 * not mention is a wildcard. A row with no conditions at all is the default. (Sets and ranges wait for their first user.)
 *
 * <p><strong>Specificity</strong> is the number of conditions a row sets; more wins. A tie is broken by the table's fixed
 * <em>precedence</em> of field names, highest first: of two rows with the same number of conditions, the one that sets the
 * higher-precedence field the other lacks wins, and so on down. Two rows that both match a context therefore never rank
 * equal: they either set different numbers of conditions, or set different fields - or set the same fields to the same
 * values, which is a duplicate and is refused when the table is built ({@link #findDuplicate} lets the caller name both
 * rows in its own error before it ever gets that far). The outcome of
 * {@link #resolve} is the same whatever order the rows were given in.
 *
 * <p><strong>Explainable:</strong> every {@link Match} carries a sentence naming the row and the conditions that matched,
 * so a screen can answer "why there?".
 *
 * <p>Immutable and thread-safe. Pure: no Spring, no I/O, no exceptions of its own (the project has one exception type,
 * and {@code shared} cannot reach it) - the module that owns the rules turns a refusal into its error code. Values are compared with
 * {@code equals}, so a caller must use the same type on both sides (a {@code UUID} row against a {@code UUID} context).
 *
 * @param <O> what a row decides
 */
public final class DecisionTable<O> {

    /** More fields than this and the ranking cannot be packed in a long; no real table comes near. */
    static final int MAX_FIELDS = 40;

    /**
     * One row. {@code conditions} maps field name to the required value; an absent field is a wildcard. The map is copied.
     *
     * @param id a name the caller can show (a rule's id); unique within a table
     */
    public record Row<O>(String id, Map<String, Object> conditions, O outcome) {

        public Row {
            if (id == null || id.isBlank()) {
                throw new IllegalArgumentException("a row needs an id");
            }
            Objects.requireNonNull(outcome, "outcome of row " + id);
            Objects.requireNonNull(conditions, "conditions of row " + id);
            Map<String, Object> copy = new LinkedHashMap<>();
            conditions.forEach((field, value) -> {
                if (field == null || field.isBlank()) {
                    throw new IllegalArgumentException("row " + id + " has a condition with no field name");
                }
                if (value == null) {
                    throw new IllegalArgumentException("row " + id + ": the condition on " + field
                            + " needs a value (leave the field out to match any)");
                }
                copy.put(field, value);
            });
            conditions = Collections.unmodifiableMap(copy);
        }
    }

    /**
     * The row that won, how many conditions it set, and why.
     *
     * @param specificity the number of conditions the winning row sets (0 for the default row)
     */
    public record Match<O>(Row<O> row, int specificity, String explanation) {
    }

    /** Two rows that set exactly the same conditions - nothing could say which applies. */
    public record Duplicate(String firstRowId, String secondRowId) {
    }

    private final List<String> precedence;
    /** Best first: the first row that matches a context is the answer. */
    private final List<Row<O>> ranked;

    private DecisionTable(List<String> precedence, List<Row<O>> ranked) {
        this.precedence = precedence;
        this.ranked = ranked;
    }

    /**
     * Builds and validates a table.
     *
     * @param precedence the field names a row may use, highest precedence first; also the tie-break order
     * @throws IllegalArgumentException for two rows with exactly the same conditions (see {@link #findDuplicate}, which
     *                                  names them without throwing), an unknown field, a repeated row id, or a bad
     *                                  precedence list
     */
    public static <O> DecisionTable<O> of(List<String> precedence, List<Row<O>> rows) {
        Objects.requireNonNull(precedence, "precedence");
        Objects.requireNonNull(rows, "rows");
        List<String> order = List.copyOf(precedence);
        if (order.size() > MAX_FIELDS) {
            throw new IllegalArgumentException("a table has at most " + MAX_FIELDS + " fields");
        }
        Set<String> known = new HashSet<>();
        for (String field : order) {
            if (field == null || field.isBlank() || !known.add(field)) {
                throw new IllegalArgumentException("precedence must list distinct, non-blank field names, got " + order);
            }
        }

        Set<String> ids = new HashSet<>();
        for (Row<O> row : rows) {
            Objects.requireNonNull(row, "a row");
            if (!ids.add(row.id())) {
                throw new IllegalArgumentException("two rows share the id " + row.id());
            }
            for (String field : row.conditions().keySet()) {
                if (!known.contains(field)) {
                    throw new IllegalArgumentException("row " + row.id() + " conditions on " + field
                            + ", which this table does not know (known: " + order + ")");
                }
            }
        }
        findDuplicate(rows).ifPresent(duplicate -> {
            throw new IllegalArgumentException("rows " + duplicate.firstRowId() + " and " + duplicate.secondRowId()
                    + " have the same conditions");
        });

        List<Row<O>> ranked = new ArrayList<>(rows);
        ranked.sort(Comparator.comparingLong((Row<O> row) -> rank(order, row)).reversed()
                .thenComparing(Row::id));
        return new DecisionTable<>(order, List.copyOf(ranked));
    }

    /**
     * The first pair of rows (in the order given) that set exactly the same conditions, or empty. A caller validating a
     * rule before saving it asks this with the existing rows plus the new one, and answers with its own error naming both.
     */
    public static <O> Optional<Duplicate> findDuplicate(List<Row<O>> rows) {
        Map<Map<String, Object>, String> byConditions = new HashMap<>();
        for (Row<O> row : rows) {
            String earlier = byConditions.putIfAbsent(row.conditions(), row.id());
            if (earlier != null) {
                return Optional.of(new Duplicate(earlier, row.id()));
            }
        }
        return Optional.empty();
    }

    /**
     * The best row whose every condition equals the context's value for that field. A field missing from the context, or
     * null in it, matches no condition on it. Empty when no row matches (a table without a default row can say "none").
     */
    public Optional<Match<O>> resolve(Map<String, ?> context) {
        Map<String, ?> values = context == null ? Map.of() : context;
        for (Row<O> row : ranked) {
            if (matches(row, values)) {
                return Optional.of(new Match<>(row, row.conditions().size(), explain(row)));
            }
        }
        return Optional.empty();
    }

    /** Number of rows. */
    public int size() {
        return ranked.size();
    }

    private static boolean matches(Row<?> row, Map<String, ?> context) {
        for (Map.Entry<String, Object> condition : row.conditions().entrySet()) {
            if (!condition.getValue().equals(context.get(condition.getKey()))) {
                return false;
            }
        }
        return true;
    }

    /** Count of conditions in the high bits, then one bit per field in precedence order (first field = highest bit). */
    private static long rank(List<String> precedence, Row<?> row) {
        long mask = 0;
        for (String field : precedence) {
            mask = (mask << 1) | (row.conditions().containsKey(field) ? 1 : 0);
        }
        return ((long) row.conditions().size() << MAX_FIELDS) | mask;
    }

    private String explain(Row<O> row) {
        if (row.conditions().isEmpty()) {
            return "row " + row.id() + " matched: it is the default (no conditions)";
        }
        String conditions = precedence.stream().filter(row.conditions()::containsKey)
                .map(field -> field + " = " + row.conditions().get(field))
                .collect(Collectors.joining(", "));
        return "row " + row.id() + " matched: " + conditions;
    }
}
