package com.oakebase.platform.api.settings;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * The kind of value a setting holds, and the only place its rules live (core plan 42).
 *
 * <p>A setting's value travels as plain JSON - {@code true}, {@code 7}, {@code "SATURDAY"}, {@code ["FRIDAY"]} - and is
 * stored as {@code jsonb}. This class turns that raw JSON value (already parsed into {@code Boolean}, {@code Number},
 * {@code String} or {@code List}) into a typed Java value and back, and refuses anything that breaks the type's
 * constraints. Every write is checked here; so is every default, when the definition is created - a setting whose own
 * default is invalid cannot exist.
 *
 * <p>Deliberately a closed, small set of types. A setting is configuration, not a data model: anything richer (a table
 * of rules, a formula) belongs to the engine that owns that concept, not to a key-value store.
 *
 * @param <T> the Java type a module reads
 */
public abstract sealed class SettingType<T> permits SettingType.Bool, SettingType.Int, SettingType.Decimal,
        SettingType.Text, SettingType.OneOf, SettingType.Time, SettingType.ListOf {

    private SettingType() {
    }

    /** Short name for the catalog and the admin screen: {@code BOOLEAN}, {@code INTEGER}, {@code ENUM} ... */
    public abstract String name();

    /**
     * @param raw the parsed JSON value; never {@code null} (an absent value means "inherit", handled elsewhere)
     * @throws IllegalArgumentException naming what is wrong, in words an administrator can act on
     */
    public abstract T fromJson(Object raw);

    /** The JSON form of a value: {@code Boolean}, {@code Number}, {@code String} or {@code List}. */
    public abstract Object toJson(T value);

    /** The constraints, for the catalog and the generated admin screen. */
    public abstract Map<String, Object> describe();

    /**
     * A value as it may appear in an error message: bounded, so a hostile 1E999999999 or a megabyte of text cannot turn a
     * 400 into an out-of-memory error (found by the audit of core plan 42).
     */
    static String shown(Object value) {
        String text = String.valueOf(value);
        return text.length() <= 40 ? text : text.substring(0, 37) + "...";
    }

    /** Constraints in a fixed order: the catalog is generated from them and must not change from one run to the next. */
    private static Map<String, Object> ordered(Object... keysAndValues) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            map.put((String) keysAndValues[i], keysAndValues[i + 1]);
        }
        return map;
    }

    // ---------------------------------------------------------------- factories

    public static SettingType<Boolean> bool() {
        return new Bool();
    }

    public static SettingType<Integer> integer(int min, int max) {
        return new Int(min, max);
    }

    public static SettingType<BigDecimal> decimal(BigDecimal min, BigDecimal max, int maxScale) {
        return new Decimal(min, max, maxScale);
    }

    public static SettingType<String> text(int maxLength) {
        return new Text(maxLength);
    }

    /** One of a fixed set of upper-case codes - the JSON form of an enum. */
    public static SettingType<String> oneOf(String... allowed) {
        return new OneOf(List.of(allowed));
    }

    /** A time of day, {@code "HH:mm"}. */
    public static SettingType<LocalTime> time() {
        return new Time();
    }

    /** A list of another type, without duplicates, between {@code minSize} and {@code maxSize} entries. */
    public static <E> SettingType<List<E>> listOf(SettingType<E> element, int minSize, int maxSize) {
        return new ListOf<>(element, minSize, maxSize);
    }

    // ---------------------------------------------------------------- the types

    public static final class Bool extends SettingType<Boolean> {
        @Override
        public String name() {
            return "BOOLEAN";
        }

        @Override
        public Boolean fromJson(Object raw) {
            if (raw instanceof Boolean value) {
                return value;
            }
            throw new IllegalArgumentException("must be true or false");
        }

        @Override
        public Object toJson(Boolean value) {
            return value;
        }

        @Override
        public Map<String, Object> describe() {
            return Map.of();
        }
    }

    public static final class Int extends SettingType<Integer> {
        private final int min;
        private final int max;

        private Int(int min, int max) {
            if (min > max) {
                throw new IllegalArgumentException("min " + min + " is above max " + max);
            }
            this.min = min;
            this.max = max;
        }

        @Override
        public String name() {
            return "INTEGER";
        }

        @Override
        public Integer fromJson(Object raw) {
            if (!(raw instanceof Number number)) {
                throw new IllegalArgumentException("must be a whole number");
            }
            BigDecimal exact;
            try {
                exact = new BigDecimal(number.toString());
            } catch (NumberFormatException e) {
                // Infinity and NaN arrive as such from a JSON exponent too large for a double (1e400).
                throw new IllegalArgumentException("must be a whole number");
            }
            if (exact.scale() < -20 || exact.scale() > 20) {
                throw new IllegalArgumentException("must be between " + min + " and " + max);
            }
            if (exact.stripTrailingZeros().scale() > 0) {
                throw new IllegalArgumentException("must be a whole number, was " + shown(exact.toPlainString()));
            }
            if (exact.compareTo(BigDecimal.valueOf(min)) < 0 || exact.compareTo(BigDecimal.valueOf(max)) > 0) {
                throw new IllegalArgumentException("must be between " + min + " and " + max + ", was " + shown(exact.toPlainString()));
            }
            return exact.intValueExact();
        }

        @Override
        public Object toJson(Integer value) {
            return value;
        }

        @Override
        public Map<String, Object> describe() {
            return ordered("min", min, "max", max);
        }
    }

    public static final class Decimal extends SettingType<BigDecimal> {
        private final BigDecimal min;
        private final BigDecimal max;
        private final int maxScale;

        private Decimal(BigDecimal min, BigDecimal max, int maxScale) {
            this.min = Objects.requireNonNull(min, "min");
            this.max = Objects.requireNonNull(max, "max");
            if (min.compareTo(max) > 0) {
                throw new IllegalArgumentException("min " + min + " is above max " + max);
            }
            this.maxScale = maxScale;
        }

        @Override
        public String name() {
            return "DECIMAL";
        }

        @Override
        public BigDecimal fromJson(Object raw) {
            BigDecimal value = null;
            try {
                // Decimals travel as strings (DecimalJsonConfig). A whole number is exact, so it is accepted; a JSON
                // fraction would reach here as a double, which has already lost digits - refuse it rather than guess.
                if (raw instanceof String text) {
                    value = new BigDecimal(text.strip());
                } else if (raw instanceof Integer || raw instanceof Long || raw instanceof java.math.BigInteger
                        || raw instanceof BigDecimal) {
                    value = new BigDecimal(raw.toString());
                } else if (raw instanceof Number) {
                    throw new IllegalArgumentException("must be sent as a string such as \"2.50\", not as a JSON number");
                }
            } catch (NumberFormatException e) {
                value = null;
            }
            if (value == null) {
                throw new IllegalArgumentException("must be a decimal number");
            }
            if (value.scale() < -50 || value.scale() > 50) {
                // 1E999999999 is a valid BigDecimal; turning it into text would allocate a gigabyte.
                throw new IllegalArgumentException("is out of range");
            }
            if (value.stripTrailingZeros().scale() > maxScale) {
                throw new IllegalArgumentException("may have at most " + maxScale + " decimal places");
            }
            if (value.compareTo(min) < 0 || value.compareTo(max) > 0) {
                throw new IllegalArgumentException("must be between " + min.toPlainString() + " and "
                        + max.toPlainString() + ", was " + shown(value.toPlainString()));
            }
            return value;
        }

        @Override
        public Object toJson(BigDecimal value) {
            return value.toPlainString();
        }

        @Override
        public Map<String, Object> describe() {
            return ordered("min", min.toPlainString(), "max", max.toPlainString(), "maxScale", maxScale);
        }
    }

    public static final class Text extends SettingType<String> {
        private final int maxLength;

        private Text(int maxLength) {
            if (maxLength < 1) {
                throw new IllegalArgumentException("maxLength must be at least 1");
            }
            this.maxLength = maxLength;
        }

        @Override
        public String name() {
            return "TEXT";
        }

        @Override
        public String fromJson(Object raw) {
            if (!(raw instanceof String value)) {
                throw new IllegalArgumentException("must be text");
            }
            String trimmed = value.strip();
            if (trimmed.isEmpty()) {
                throw new IllegalArgumentException("must not be blank");
            }
            if (trimmed.chars().anyMatch(Character::isISOControl)) {
                // A NUL byte would be refused by the database as an unrelated conflict; line breaks have no place in a setting.
                throw new IllegalArgumentException("must not contain control characters");
            }
            if (trimmed.length() > maxLength) {
                throw new IllegalArgumentException("may be at most " + maxLength + " characters");
            }
            return trimmed;
        }

        @Override
        public Object toJson(String value) {
            return value;
        }

        @Override
        public Map<String, Object> describe() {
            return Map.of("maxLength", maxLength);
        }
    }

    public static final class OneOf extends SettingType<String> {
        private final List<String> allowed;

        private OneOf(List<String> allowed) {
            if (allowed.isEmpty()) {
                throw new IllegalArgumentException("an enum setting needs at least one allowed value");
            }
            if (new LinkedHashSet<>(allowed).size() != allowed.size()) {
                throw new IllegalArgumentException("allowed values repeat: " + allowed);
            }
            this.allowed = List.copyOf(allowed);
        }

        @Override
        public String name() {
            return "ENUM";
        }

        @Override
        public String fromJson(Object raw) {
            if (raw instanceof String value && allowed.contains(value)) {
                return value;
            }
            throw new IllegalArgumentException("must be one of " + allowed);
        }

        @Override
        public Object toJson(String value) {
            return value;
        }

        @Override
        public Map<String, Object> describe() {
            return Map.of("allowed", allowed);
        }
    }

    public static final class Time extends SettingType<LocalTime> {
        @Override
        public String name() {
            return "TIME";
        }

        @Override
        public LocalTime fromJson(Object raw) {
            if (raw instanceof String value && value.matches("\\d{2}:\\d{2}")) {
                try {
                    return LocalTime.parse(value);
                } catch (DateTimeParseException e) {
                    // falls through to the message below
                }
            }
            throw new IllegalArgumentException("must be a time of day as HH:mm, for example \"06:00\"");
        }

        @Override
        public Object toJson(LocalTime value) {
            return String.format("%02d:%02d", value.getHour(), value.getMinute());
        }

        @Override
        public Map<String, Object> describe() {
            return Map.of("format", "HH:mm");
        }
    }

    public static final class ListOf<E> extends SettingType<List<E>> {
        private final SettingType<E> element;
        private final int minSize;
        private final int maxSize;

        private ListOf(SettingType<E> element, int minSize, int maxSize) {
            this.element = Objects.requireNonNull(element, "element type");
            if (minSize < 0 || minSize > maxSize) {
                throw new IllegalArgumentException("invalid size bounds " + minSize + ".." + maxSize);
            }
            this.minSize = minSize;
            this.maxSize = maxSize;
        }

        @Override
        public String name() {
            return "LIST";
        }

        @Override
        public List<E> fromJson(Object raw) {
            if (!(raw instanceof List<?> values)) {
                throw new IllegalArgumentException("must be a list");
            }
            if (values.size() < minSize || values.size() > maxSize) {
                throw new IllegalArgumentException("must have between " + minSize + " and " + maxSize + " entries");
            }
            List<E> result = new ArrayList<>();
            Set<E> seen = new LinkedHashSet<>();
            for (int i = 0; i < values.size(); i++) {
                Object entry = values.get(i);
                if (entry == null) {
                    throw new IllegalArgumentException("entry " + (i + 1) + " is empty");
                }
                E value;
                try {
                    value = element.fromJson(entry);
                } catch (IllegalArgumentException e) {
                    throw new IllegalArgumentException("entry " + (i + 1) + " " + e.getMessage());
                }
                if (!seen.add(value)) {
                    throw new IllegalArgumentException("entry " + (i + 1) + " repeats " + shown(entry));
                }
                result.add(value);
            }
            return List.copyOf(result);
        }

        @Override
        public Object toJson(List<E> value) {
            return value.stream().map(element::toJson).toList();
        }

        @Override
        public Map<String, Object> describe() {
            Map<String, Object> description = new LinkedHashMap<>();
            description.put("element", element.name());
            description.put("elementConstraints", element.describe());
            description.put("minSize", minSize);
            description.put("maxSize", maxSize);
            return description;
        }
    }
}
