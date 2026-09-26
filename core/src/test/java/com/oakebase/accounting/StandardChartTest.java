package com.oakebase.accounting;

import com.oakebase.accounting.api.type.AccountRole;
import com.oakebase.accounting.internal.domain.StandardChart;
import com.oakebase.accounting.internal.domain.StandardChart.Line;
import com.oakebase.shared.Code;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/** The template every new organization's chart is built from (plan 18, C), no database. */
@DisplayName("standard chart of accounts")
class StandardChartTest {

    @Test
    @DisplayName("maps every AccountRole exactly once — a new role without a line here fails the build")
    void everyRoleOnce() {
        List<AccountRole> roles = StandardChart.LINES.stream().map(Line::role).filter(Objects::nonNull).toList();

        assertThat(roles).doesNotHaveDuplicates().containsExactlyInAnyOrder(AccountRole.values());
    }

    @Test
    @DisplayName("codes are valid and unique; each parent comes first, is a heading, and has the same type")
    void wellFormedTree() {
        Map<String, Line> seen = new HashMap<>();
        for (Line line : StandardChart.LINES) {
            Code.of(line.code());
            assertThat(seen).as("duplicate code %s", line.code()).doesNotContainKey(line.code());
            if (line.parentCode() != null) {
                Line parent = seen.get(line.parentCode());
                assertThat(parent).as("parent of %s must precede it", line.code()).isNotNull();
                assertThat(parent.postable()).as("parent %s must be a heading", parent.code()).isFalse();
                assertThat(parent.type()).as("type of %s", line.code()).isEqualTo(line.type());
            }
            seen.put(line.code(), line);
        }
    }

    @Test
    @DisplayName("headings carry no role; only the two contra accounts override their type's normal side")
    void headingsAndContras() {
        assertThat(StandardChart.LINES).filteredOn(l -> !l.postable()).allMatch(l -> l.role() == null);
        assertThat(StandardChart.LINES).filteredOn(l -> l.normalBalance() != null)
                .extracting(Line::role)
                .containsExactlyInAnyOrder(AccountRole.ACCUM_DEPRECIATION, AccountRole.DRAWINGS);
    }
}
