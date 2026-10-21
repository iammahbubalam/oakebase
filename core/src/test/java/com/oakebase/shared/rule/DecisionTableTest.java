package com.oakebase.shared.rule;

import com.oakebase.shared.rule.DecisionTable.Match;
import com.oakebase.shared.rule.DecisionTable.Row;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The decision-table matcher (architecture 04, E4), no database and no Spring: most-specific wins, precedence breaks
 * ties, duplicates are refused when the table is built, the answer does not depend on the order of the rows, and a
 * differently-written brute-force oracle agrees on thousands of random tables.
 */
@DisplayName("decision table")
class DecisionTableTest {

    /** The fields of the account-determination use, highest precedence first. */
    private static final List<String> FIELDS = List.of("location", "orgUnit", "category", "payment", "reason");

    private static Row<String> row(String id, String outcome, Object... fieldAndValue) {
        Map<String, Object> conditions = new LinkedHashMap<>();
        for (int i = 0; i < fieldAndValue.length; i += 2) {
            conditions.put((String) fieldAndValue[i], fieldAndValue[i + 1]);
        }
        return new Row<>(id, conditions, outcome);
    }

    private static DecisionTable<String> table(Row<String>... rows) {
        return DecisionTable.of(FIELDS, List.of(rows));
    }

    private static Optional<String> winner(DecisionTable<String> table, Object... fieldAndValue) {
        Map<String, Object> context = new LinkedHashMap<>();
        for (int i = 0; i < fieldAndValue.length; i += 2) {
            context.put((String) fieldAndValue[i], fieldAndValue[i + 1]);
        }
        return table.resolve(context).map(match -> match.row().outcome());
    }

    // ---------------------------------------------------------------- resolving

    @Test
    @DisplayName("nothing matches in an empty table, and in a table without a default for a context no row fits")
    void noMatch() {
        assertThat(DecisionTable.<String>of(FIELDS, List.of()).resolve(Map.of("location", "S1"))).isEmpty();
        assertThat(winner(table(row("r1", "milk", "category", "MILK")), "category", "GHEE")).isEmpty();
        assertThat(winner(table(row("r1", "milk", "category", "MILK")))).isEmpty();
    }

    @Test
    @DisplayName("a row with no conditions is the default and matches any context, even an empty one")
    void defaultRow() {
        DecisionTable<String> table = table(row("d", "default"));

        assertThat(winner(table)).contains("default");
        assertThat(winner(table, "location", "S1", "category", "MILK")).contains("default");
        assertThat(table.resolve(null).orElseThrow().specificity()).isZero();
    }

    @Test
    @DisplayName("a more specific row beats the default, and only for the context it fits")
    void specificBeatsDefault() {
        DecisionTable<String> table = table(row("d", "default"), row("m", "milk", "category", "MILK"));

        assertThat(winner(table, "category", "MILK")).contains("milk");
        assertThat(winner(table, "category", "GHEE")).contains("default");
        assertThat(winner(table, "location", "S1")).contains("default");
    }

    @Test
    @DisplayName("more conditions win over fewer, even when the fewer includes a higher-precedence field")
    void countBeatsPrecedence() {
        DecisionTable<String> table = table(
                row("shop", "by-shop", "location", "S1"),
                row("milkCash", "milk-cash", "category", "MILK", "payment", "CASH"));

        assertThat(winner(table, "location", "S1", "category", "MILK", "payment", "CASH")).contains("milk-cash");
        assertThat(winner(table, "location", "S1", "category", "MILK", "payment", "BANK")).contains("by-shop");
    }

    @Test
    @DisplayName("the same number of conditions: the higher-precedence field wins, and the precedence list is what decides")
    void precedenceBreaksTies() {
        Row<String> shop = row("shop", "by-shop", "location", "S1");
        Row<String> category = row("cat", "by-category", "category", "MILK");

        assertThat(winner(DecisionTable.of(FIELDS, List.of(shop, category)), "location", "S1", "category", "MILK"))
                .contains("by-shop");
        assertThat(winner(DecisionTable.of(List.of("category", "location"), List.of(shop, category)),
                "location", "S1", "category", "MILK")).contains("by-category");
    }

    @Test
    @DisplayName("ties are broken down the whole precedence list, not just the first field")
    void precedenceDownTheList() {
        DecisionTable<String> table = table(
                row("a", "unit+reason", "orgUnit", "U1", "reason", "LOSS"),
                row("b", "unit+payment", "orgUnit", "U1", "payment", "CASH"),
                row("c", "category+payment", "category", "MILK", "payment", "CASH"));

        // a and b tie on count and first field; payment outranks reason, so b beats a. c lacks orgUnit.
        assertThat(winner(table, "orgUnit", "U1", "reason", "LOSS", "payment", "CASH")).contains("unit+payment");
        assertThat(winner(table, "orgUnit", "U1", "reason", "LOSS")).contains("unit+reason");
        assertThat(winner(table, "category", "MILK", "payment", "CASH")).contains("category+payment");
    }

    @Test
    @DisplayName("rows that set the same fields to different values never compete: the context picks")
    void sameFieldsDifferentValues() {
        DecisionTable<String> table = table(row("s1", "shop-1", "location", "S1"), row("s2", "shop-2", "location", "S2"));

        assertThat(winner(table, "location", "S1")).contains("shop-1");
        assertThat(winner(table, "location", "S2")).contains("shop-2");
        assertThat(winner(table, "location", "S3")).isEmpty();
    }

    @Test
    @DisplayName("a field missing from the context, or null in it, matches no condition on it")
    void missingContext() {
        DecisionTable<String> table = table(row("d", "default"), row("m", "milk", "category", "MILK"));
        Map<String, Object> withNull = new LinkedHashMap<>();
        withNull.put("category", null);

        assertThat(table.resolve(withNull).orElseThrow().row().outcome()).isEqualTo("default");
        assertThat(winner(table, "location", "S1")).contains("default");
    }

    @Test
    @DisplayName("values are compared by equals: ids match as ids, and an id never equals its string form")
    void typedValues() {
        UUID shop = UUID.randomUUID();
        DecisionTable<String> table = table(row("s", "shop", "location", shop));

        assertThat(winner(table, "location", shop)).contains("shop");
        assertThat(winner(table, "location", UUID.fromString(shop.toString()))).contains("shop");
        assertThat(winner(table, "location", shop.toString())).isEmpty();
    }

    @Test
    @DisplayName("the answer does not depend on the order the rows were given in")
    void orderIndependent() {
        List<Row<String>> rows = List.of(
                row("d", "default"),
                row("a", "A", "location", "S1"),
                row("b", "B", "category", "MILK"),
                row("c", "C", "category", "MILK", "payment", "CASH"),
                row("e", "E", "orgUnit", "U1", "reason", "LOSS"));
        Map<String, Object> context = Map.of("location", "S1", "category", "MILK", "payment", "CASH", "orgUnit", "U1");
        String expected = DecisionTable.of(FIELDS, rows).resolve(context).orElseThrow().row().id();

        Random random = new Random(7);
        for (int i = 0; i < 100; i++) {
            List<Row<String>> shuffled = new ArrayList<>(rows);
            Collections.shuffle(shuffled, random);
            assertThat(DecisionTable.of(FIELDS, shuffled).resolve(context).orElseThrow().row().id()).isEqualTo(expected);
        }
    }

    // ---------------------------------------------------------------- explaining

    @Test
    @DisplayName("a match says which row won, how specific it was and which conditions matched, in precedence order")
    void explanation() {
        DecisionTable<String> table = table(row("r7", "x", "payment", "CASH", "location", "S1"));

        Match<String> match = table.resolve(Map.of("location", "S1", "payment", "CASH", "reason", "LOSS")).orElseThrow();

        assertThat(match.specificity()).isEqualTo(2);
        assertThat(match.explanation()).isEqualTo("row r7 matched: location = S1, payment = CASH");
        assertThat(table(row("d", "x")).resolve(Map.of()).orElseThrow().explanation())
                .isEqualTo("row d matched: it is the default (no conditions)");
    }

    // ---------------------------------------------------------------- building

    @Test
    @DisplayName("two rows with exactly the same conditions are refused when the table is built, naming both")
    void duplicatesAreRefused() {
        List<Row<String>> rows = List.of(row("first", "A", "location", "S1", "category", "MILK"),
                row("other", "C", "location", "S2"),
                row("second", "B", "category", "MILK", "location", "S1"));

        assertThatThrownBy(() -> DecisionTable.of(FIELDS, rows))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("first and second");
        assertThatThrownBy(() -> table(row("d1", "A"), row("d2", "B")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("d1 and d2");
    }

    @Test
    @DisplayName("a caller can ask for the clash without a table, and gets the first pair in the order given - or none")
    void findDuplicate() {
        Optional<DecisionTable.Duplicate> clash = DecisionTable.findDuplicate(List.of(
                row("a", "A", "location", "S1"), row("b", "B", "location", "S2"),
                row("c", "C", "location", "S1"), row("d", "D", "location", "S2")));

        assertThat(clash).contains(new DecisionTable.Duplicate("a", "c"));
        assertThat(DecisionTable.findDuplicate(List.of(row("a", "A", "location", "S1"), row("b", "B")))).isEmpty();
        assertThat(DecisionTable.findDuplicate(List.<Row<String>>of())).isEmpty();
    }

    @Test
    @DisplayName("a repeated row id, an unknown field, a missing outcome or a bad condition is refused")
    void badRows() {
        assertThatThrownBy(() -> table(row("x", "A", "location", "S1"), row("x", "B", "location", "S2")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("share the id x");
        assertThatThrownBy(() -> table(row("x", "A", "colour", "red")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("colour");
        assertThatThrownBy(() -> new Row<String>("x", Map.of(), null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new Row<>(" ", Map.of(), "A")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> row("x", "A", "location", null)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("needs a value");
        assertThatThrownBy(() -> new Row<>("x", Map.of(" ", "v"), "A")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("the precedence list must be distinct, non-blank names and small enough to rank")
    void badPrecedence() {
        assertThatThrownBy(() -> DecisionTable.<String>of(List.of("a", "a"), List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DecisionTable.<String>of(List.of("a", " "), List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        List<String> tooMany = IntStream.rangeClosed(0, DecisionTable.MAX_FIELDS).mapToObj(i -> "f" + i).toList();
        assertThatThrownBy(() -> DecisionTable.<String>of(tooMany, List.of())).isInstanceOf(IllegalArgumentException.class);
        List<String> exactly = IntStream.range(0, DecisionTable.MAX_FIELDS).mapToObj(i -> "f" + i).toList();
        assertThat(DecisionTable.<String>of(exactly, List.of()).size()).isZero();
    }

    @Test
    @DisplayName("a row keeps its own copy of the conditions: changing the caller's map later changes nothing")
    void rowsAreImmutable() {
        Map<String, Object> conditions = new LinkedHashMap<>();
        conditions.put("location", "S1");
        Row<String> row = new Row<>("r", conditions, "A");
        DecisionTable<String> table = DecisionTable.of(FIELDS, List.of(row));

        conditions.put("location", "S2");
        conditions.put("category", "MILK");

        assertThat(winner(table, "location", "S1")).contains("A");
        assertThatThrownBy(() -> row.conditions().put("x", "y")).isInstanceOf(UnsupportedOperationException.class);
    }

    // ---------------------------------------------------------------- an independent oracle

    /**
     * The expected winner, written without the packed rank or the pre-sorted list: keep the matching rows, then pick the
     * one with the most conditions, breaking ties by walking the precedence list for the first field one has and the
     * other lacks.
     */
    private static Optional<String> oracle(List<Row<String>> rows, Map<String, Object> context) {
        List<Row<String>> matching = rows.stream()
                .filter(r -> r.conditions().entrySet().stream().allMatch(c -> c.getValue().equals(context.get(c.getKey()))))
                .toList();
        Row<String> best = null;
        for (Row<String> candidate : matching) {
            if (best == null || beats(candidate, best)) {
                best = candidate;
            }
        }
        return Optional.ofNullable(best).map(Row::id);
    }

    private static boolean beats(Row<String> a, Row<String> b) {
        if (a.conditions().size() != b.conditions().size()) {
            return a.conditions().size() > b.conditions().size();
        }
        for (String field : FIELDS) {
            boolean hasA = a.conditions().containsKey(field);
            boolean hasB = b.conditions().containsKey(field);
            if (hasA != hasB) {
                return hasA;
            }
        }
        throw new AssertionError("two matching rows cannot be equal: " + a + " / " + b);
    }

    @Test
    @DisplayName("agrees with a brute-force oracle on 3,000 random tables and contexts")
    void agreesWithTheOracle() {
        Random random = new Random(20261021);
        String[] values = {"a", "b", "c"};
        for (int round = 0; round < 3000; round++) {
            Set<Map<String, Object>> seen = new HashSet<>();
            List<Row<String>> rows = new ArrayList<>();
            int wanted = random.nextInt(25);
            for (int i = 0; i < wanted; i++) {
                Map<String, Object> conditions = new LinkedHashMap<>();
                for (String field : FIELDS) {
                    if (random.nextInt(3) == 0) {
                        conditions.put(field, values[random.nextInt(values.length)]);
                    }
                }
                if (seen.add(conditions)) {
                    rows.add(new Row<>("r" + i, conditions, "o" + i));
                }
            }
            DecisionTable<String> table = DecisionTable.of(FIELDS, rows);
            for (int probe = 0; probe < 8; probe++) {
                Map<String, Object> context = new LinkedHashMap<>();
                for (String field : FIELDS) {
                    if (random.nextInt(4) != 0) {
                        context.put(field, values[random.nextInt(values.length)]);
                    }
                }
                assertThat(table.resolve(context).map(m -> m.row().id()))
                        .as("round %d, context %s", round, context)
                        .isEqualTo(oracle(rows, context));
            }
        }
    }
}
