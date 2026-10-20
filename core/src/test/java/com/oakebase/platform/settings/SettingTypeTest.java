package com.oakebase.platform.settings;

import com.oakebase.platform.api.security.ScopeType;
import com.oakebase.platform.api.settings.SettingDefinition;
import com.oakebase.platform.api.settings.SettingType;
import com.oakebase.support.TestPermissions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The value rules of the settings engine, with no Spring and no database (core plan 42): what a type accepts, what it
 * normalises, and that a definition cannot be born with a default its own type would refuse.
 */
@DisplayName("setting types and definitions")
class SettingTypeTest {

    @Test
    @DisplayName("a boolean is only true or false - not the text \"true\", not 1")
    void booleanIsStrict() {
        SettingType<Boolean> type = SettingType.bool();
        assertThat(type.fromJson(true)).isTrue();
        assertThatThrownBy(() -> type.fromJson("true")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> type.fromJson(1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("an integer is whole and inside its bounds, and 7.0 counts as whole")
    void integerBounds() {
        SettingType<Integer> type = SettingType.integer(0, 30);
        assertThat(type.fromJson(7)).isEqualTo(7);
        assertThat(type.fromJson(7.0)).isEqualTo(7);
        assertThatThrownBy(() -> type.fromJson(7.5)).hasMessageContaining("whole number");
        assertThatThrownBy(() -> type.fromJson(31)).hasMessageContaining("between 0 and 30");
        assertThatThrownBy(() -> type.fromJson(-1)).hasMessageContaining("between 0 and 30");
        assertThatThrownBy(() -> type.fromJson("7")).hasMessageContaining("whole number");
    }

    @Test
    @DisplayName("a decimal is exchanged as a string; a whole JSON number is exact and accepted; a fractional JSON number is refused")
    void decimalRules() {
        SettingType<BigDecimal> type = SettingType.decimal(BigDecimal.ZERO, new BigDecimal("100"), 2);
        assertThat(type.fromJson("2.50")).isEqualByComparingTo("2.5");
        assertThat(type.fromJson(2)).isEqualByComparingTo("2");
        assertThat(type.fromJson(new BigDecimal("2.5"))).isEqualByComparingTo("2.5");
        assertThat(type.toJson(new BigDecimal("2.50"))).isEqualTo("2.50");
        // A JSON fraction arrives as a double that has already lost digits (12345678901234567890.25 -> 1.2345678901234567E19).
        assertThatThrownBy(() -> type.fromJson(2.5)).hasMessageContaining("as a string");
        assertThatThrownBy(() -> type.fromJson("2.555")).hasMessageContaining("at most 2 decimal places");
        assertThatThrownBy(() -> type.fromJson("100.01")).hasMessageContaining("between 0 and 100");
        assertThatThrownBy(() -> type.fromJson("abc")).hasMessageContaining("decimal number");
    }

    @Test
    @DisplayName("a hostile number cannot make an error message huge or run out of memory (audit finding: 1E999999999 allocated a gigabyte)")
    void hostileNumbersAreBounded() {
        SettingType<BigDecimal> decimal = SettingType.decimal(BigDecimal.ZERO, new BigDecimal("100"), 2);
        SettingType<Integer> integer = SettingType.integer(0, 30);

        assertThatThrownBy(() -> decimal.fromJson("1E999999999")).hasMessageContaining("out of range");
        assertThatThrownBy(() -> decimal.fromJson("1E-999999999")).hasMessageContaining("out of range");
        assertThatThrownBy(() -> integer.fromJson(new BigDecimal("1E999999999"))).isInstanceOf(IllegalArgumentException.class)
                .satisfies(e -> assertThat(e.getMessage().length()).isLessThan(120));
        assertThatThrownBy(() -> integer.fromJson(Double.POSITIVE_INFINITY)).hasMessageContaining("whole number");
        assertThatThrownBy(() -> integer.fromJson(Double.NaN)).hasMessageContaining("whole number");
        assertThatThrownBy(() -> decimal.fromJson("9".repeat(5000))).satisfies(e -> assertThat(e.getMessage().length()).isLessThan(200));
        assertThatThrownBy(() -> SettingType.listOf(SettingType.text(5), 0, 3).fromJson(List.of("x".repeat(100_000), "x".repeat(100_000))))
                .satisfies(e -> assertThat(e.getMessage().length()).isLessThan(200));
    }

    @Test
    @DisplayName("text is stripped, never blank, and bounded")
    void textRules() {
        SettingType<String> type = SettingType.text(5);
        assertThat(type.fromJson("  abc ")).isEqualTo("abc");
        assertThatThrownBy(() -> type.fromJson("   ")).hasMessageContaining("blank");
        assertThatThrownBy(() -> type.fromJson("abcdef")).hasMessageContaining("at most 5");
        assertThatThrownBy(() -> type.fromJson(5)).hasMessageContaining("text");
        // A NUL byte used to reach the database and come back as an unrelated 409; line breaks have no place in a setting.
        assertThatThrownBy(() -> type.fromJson("a\u0000b")).hasMessageContaining("control characters");
        assertThatThrownBy(() -> type.fromJson("a\nb")).hasMessageContaining("control characters");
    }

    @Test
    @DisplayName("an enum accepts only its listed codes, case-sensitively")
    void enumRules() {
        SettingType<String> type = SettingType.oneOf("SATURDAY", "SUNDAY");
        assertThat(type.fromJson("SUNDAY")).isEqualTo("SUNDAY");
        assertThatThrownBy(() -> type.fromJson("sunday")).hasMessageContaining("one of [SATURDAY, SUNDAY]");
        assertThatThrownBy(() -> SettingType.oneOf("A", "A")).hasMessageContaining("repeat");
        assertThatThrownBy(SettingType::oneOf).hasMessageContaining("at least one");
    }

    @Test
    @DisplayName("a time of day is HH:mm and a real time")
    void timeRules() {
        SettingType<LocalTime> type = SettingType.time();
        assertThat(type.fromJson("04:30")).isEqualTo(LocalTime.of(4, 30));
        assertThat(type.toJson(LocalTime.of(4, 5))).isEqualTo("04:05");
        assertThatThrownBy(() -> type.fromJson("25:00")).hasMessageContaining("HH:mm");
        assertThatThrownBy(() -> type.fromJson("4:30")).hasMessageContaining("HH:mm");
        assertThatThrownBy(() -> type.fromJson(430)).hasMessageContaining("HH:mm");
    }

    @Test
    @DisplayName("a list checks its size, each entry, and refuses repeats - naming the entry")
    void listRules() {
        SettingType<List<String>> type = SettingType.listOf(SettingType.oneOf("FRIDAY", "SATURDAY", "SUNDAY"), 0, 2);
        assertThat(type.fromJson(List.of("FRIDAY"))).containsExactly("FRIDAY");
        assertThat(type.fromJson(List.of())).isEmpty();
        assertThatThrownBy(() -> type.fromJson(List.of("FRIDAY", "SATURDAY", "SUNDAY")))
                .hasMessageContaining("between 0 and 2");
        assertThatThrownBy(() -> type.fromJson(List.of("FRIDAY", "MONDAY"))).hasMessageContaining("entry 2");
        assertThatThrownBy(() -> type.fromJson(List.of("FRIDAY", "FRIDAY"))).hasMessageContaining("repeats");
        assertThatThrownBy(() -> type.fromJson("FRIDAY")).hasMessageContaining("must be a list");
    }

    @Test
    @DisplayName("a definition whose default its own type refuses cannot be created")
    void defaultMustFitItsType() {
        assertThatThrownBy(() -> SettingDefinition.of("testing.area.bad", SettingType.integer(1, 10), 99)
                .group("g").label("l").help("h")
                .permissions(TestPermissions.Code.ALPHA, TestPermissions.Code.BETA).build())
                .hasMessageContaining("testing.area.bad: the default");
    }

    @Test
    @DisplayName("a key is module.area.name in lower snake case, and everything the screen shows is required")
    void definitionShape() {
        var builder = SettingDefinition.of("Bad Key", SettingType.bool(), true).group("g").label("l").help("h")
                .permissions(TestPermissions.Code.ALPHA, TestPermissions.Code.BETA);
        assertThatThrownBy(builder::build).hasMessageContaining("module.area.name");

        assertThatThrownBy(() -> SettingDefinition.of("a.b", SettingType.bool(), true).group("g").label("l").help("h")
                .permissions(TestPermissions.Code.ALPHA, TestPermissions.Code.BETA).build())
                .hasMessageContaining("module.area.name");
        assertThatThrownBy(() -> SettingDefinition.of("testing.area.ok", SettingType.bool(), true).label("l").help("h")
                .permissions(TestPermissions.Code.ALPHA, TestPermissions.Code.BETA).build())
                .hasMessageContaining("group is required");
        assertThatThrownBy(() -> SettingDefinition.of("testing.area.ok", SettingType.bool(), true).group("g").label("l")
                .help("h").build())
                .hasMessageContaining("read permission");
    }

    @Test
    @DisplayName("a key longer than the column holds is refused when the definition is created, not when the database refuses it")
    void keyLengthIsBounded() {
        String longKey = "testing.area." + "a".repeat(100);
        assertThatThrownBy(() -> SettingDefinition.of(longKey, SettingType.bool(), true).group("g").label("l").help("h")
                .permissions(TestPermissions.Code.ALPHA, TestPermissions.Code.BETA).build())
                .hasMessageContaining("at most 100");
    }

    @Test
    @DisplayName("scopes default to the organization, and the module is the key's first segment")
    void defaultsAndModule() {
        SettingDefinition<Boolean> definition = SettingDefinition.of("testing.area.ok", SettingType.bool(), true)
                .group("g").label("l").help("h").permissions(TestPermissions.Code.ALPHA, TestPermissions.Code.BETA).build();
        assertThat(definition.scopes()).containsExactly(ScopeType.ORGANIZATION);
        assertThat(definition.module()).isEqualTo("testing");
        assertThat(definition.defaultJson()).isEqualTo(true);
    }
}
