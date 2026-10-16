package com.oakebase.inventory;

import com.oakebase.inventory.api.type.AdjustmentReason;
import com.oakebase.inventory.api.type.StockCountStatus;
import com.oakebase.inventory.internal.domain.StockBalance;
import com.oakebase.inventory.internal.domain.StockCount;
import com.oakebase.inventory.internal.domain.StockCount.Booked;
import com.oakebase.inventory.internal.domain.StockCount.LineSpec;
import com.oakebase.inventory.internal.error.InventoryError;
import com.oakebase.platform.api.error.DomainException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Core plan 28: the count's own rules, with no database and no Spring. */
@DisplayName("stock count aggregate")
class StockCountRulesTest {

    private static final UUID ORG = UUID.randomUUID();
    private static final UUID PLACE = UUID.randomUUID();
    private static final UUID MILK = UUID.randomUUID();
    private static final UUID GHEE = UUID.randomUUID();
    private static final Instant WHEN = Instant.parse("2026-10-15T10:00:00Z");

    private static LineSpec line(UUID product, String counted) {
        return new LineSpec(product, StockBalance.NIL_BATCH, counted == null ? null : new BigDecimal(counted), null, null);
    }

    private static StockCount draft(LineSpec... lines) {
        StockCount count = StockCount.open(ORG, "CNT-1", PLACE, null, WHEN, null, List.of(lines));
        count.getLines().forEach(l -> ReflectionTestUtils.setField(l, "id", UUID.randomUUID()));
        return count;
    }

    private static Map<UUID, Booked> booked(StockCount count) {
        Map<UUID, Booked> result = new HashMap<>();
        count.countedLines().forEach(l -> result.put(l.getId(), new Booked(BigDecimal.TEN, BigDecimal.ONE.negate(), BigDecimal.TEN)));
        return result;
    }

    private static InventoryError codeOf(Throwable e) {
        return (InventoryError) ((DomainException) e).errorCode();
    }

    @Test
    @DisplayName("starts as a draft; a line with no counted quantity is 'not counted', and 0 is 'counted, none found'")
    void uncountedIsNotZero() {
        StockCount count = draft(line(MILK, null), line(GHEE, "0"));
        assertThat(count.getStatus()).isEqualTo(StockCountStatus.DRAFT);
        assertThat(count.countedLines()).hasSize(1);
        assertThat(count.countedLines().getFirst().getProductId()).isEqualTo(GHEE);
    }

    @Test
    @DisplayName("one line per product and batch; nothing negative; only reasons a count can give")
    void lineRules() {
        assertThatThrownBy(() -> draft(line(MILK, "1"), line(MILK, "2"))).extracting(StockCountRulesTest::codeOf)
                .isEqualTo(InventoryError.COUNT_LINE_INVALID);
        assertThatThrownBy(() -> draft(line(MILK, "-1"))).extracting(StockCountRulesTest::codeOf)
                .isEqualTo(InventoryError.COUNT_LINE_INVALID);
        assertThatThrownBy(() -> draft(new LineSpec(MILK, StockBalance.NIL_BATCH, BigDecimal.ONE, null, AdjustmentReason.TRANSIT_LOSS)))
                .extracting(StockCountRulesTest::codeOf).isEqualTo(InventoryError.COUNT_LINE_INVALID);
        assertThatThrownBy(() -> draft(new LineSpec(MILK, StockBalance.NIL_BATCH, BigDecimal.ONE, null, AdjustmentReason.OPENING_BALANCE)))
                .extracting(StockCountRulesTest::codeOf).isEqualTo(InventoryError.COUNT_LINE_INVALID);
        assertThatCode(() -> draft(new LineSpec(MILK, StockBalance.NIL_BATCH, BigDecimal.ONE, null, AdjustmentReason.WASTAGE)))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("a count with nothing counted cannot be posted")
    void emptyCannotPost() {
        StockCount count = draft(line(MILK, null));
        assertThatThrownBy(() -> count.post(WHEN, UUID.randomUUID(), Map.of())).extracting(StockCountRulesTest::codeOf)
                .isEqualTo(InventoryError.COUNT_EMPTY);
        assertThat(count.getStatus()).isEqualTo(StockCountStatus.DRAFT);
    }

    @Test
    @DisplayName("posting freezes what was booked and closes the count; it cannot be posted, edited or cancelled again")
    void postedIsImmutable() {
        StockCount count = draft(line(MILK, "5"));
        count.post(WHEN, UUID.randomUUID(), booked(count));

        assertThat(count.getStatus()).isEqualTo(StockCountStatus.POSTED);
        assertThat(count.getPostedAt()).isEqualTo(WHEN);
        assertThat(count.getLines().getFirst().getBookedVariance()).isEqualByComparingTo("-1");
        assertThatThrownBy(() -> count.post(WHEN, UUID.randomUUID(), booked(count))).extracting(StockCountRulesTest::codeOf)
                .isEqualTo(InventoryError.COUNT_NOT_DRAFT);
        assertThatThrownBy(() -> count.replaceLines(List.of(line(MILK, "1")), null)).extracting(StockCountRulesTest::codeOf)
                .isEqualTo(InventoryError.COUNT_NOT_DRAFT);
        assertThatThrownBy(count::cancel).extracting(StockCountRulesTest::codeOf).isEqualTo(InventoryError.COUNT_NOT_DRAFT);
    }

    @Test
    @DisplayName("a draft can be told when the shelf was really counted - the variance is measured as of that moment")
    void countedAtCanMoveWhileDraft() {
        StockCount count = draft(line(MILK, "5"));
        Instant later = WHEN.plusSeconds(3600);
        count.replaceLines(List.of(line(MILK, "5")), later);
        assertThat(count.getOccurredAt()).isEqualTo(later);
        count.replaceLines(List.of(line(MILK, "5")), null);
        assertThat(count.getOccurredAt()).as("absent keeps it").isEqualTo(later);
    }

    @Test
    @DisplayName("a sheet holds at most 2000 lines")
    void sheetIsBounded() {
        List<LineSpec> tooMany = java.util.stream.IntStream.range(0, StockCount.MAX_LINES + 1)
                .mapToObj(i -> line(UUID.randomUUID(), "1")).toList();
        assertThatThrownBy(() -> draft(tooMany.toArray(LineSpec[]::new))).extracting(StockCountRulesTest::codeOf)
                .isEqualTo(InventoryError.COUNT_LINE_INVALID);
    }

    @Test
    @DisplayName("a draft can be re-filled and cancelled; a cancelled count cannot be posted")
    void cancelAndEdit() {
        StockCount count = draft(line(MILK, null));
        count.replaceLines(List.of(line(MILK, "3"), line(GHEE, "1")), null);
        assertThat(count.getLines()).hasSize(2);
        count.cancel();
        assertThat(count.getStatus()).isEqualTo(StockCountStatus.CANCELLED);
        assertThatThrownBy(() -> count.post(WHEN, UUID.randomUUID(), booked(count))).extracting(StockCountRulesTest::codeOf)
                .isEqualTo(InventoryError.COUNT_NOT_DRAFT);
    }
}
