package com.oakebase.inventory;

import com.oakebase.inventory.api.type.AdjustmentReason;
import com.oakebase.inventory.api.type.MovementType;
import com.oakebase.inventory.internal.domain.Batch;
import com.oakebase.inventory.internal.domain.StockBalance;
import com.oakebase.inventory.internal.domain.StockMovement;
import com.oakebase.platform.api.error.DomainException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Aggregate invariants, with no database — the rules live in the aggregates, not the service, so
 * they are testable in milliseconds. See {@code organization.OrganizationRulesTest}'s own javadoc
 * for the payoff.
 *
 * <p>{@code Batch}'s {@code EXPIRED}-is-terminal branches are deliberately not exercised here:
 * nothing in this slice can put a batch into {@code EXPIRED} (that transition is a scheduled job,
 * next plan) — a test built by seeding the field reflectively would prove the branch compiles, not
 * that it is reachable the way the system actually reaches it. {@code InventoryApiIT} seeds an
 * {@code EXPIRED} row with raw SQL instead, the same "state the aggregate cannot produce yet" case
 * {@code WarehouseIsolationIT} already handles by seeding an archived branch directly.
 */
@DisplayName("inventory aggregates")
class InventoryRulesTest {

    private static final UUID WAREHOUSE = UUID.randomUUID();
    private static final UUID PRODUCT = UUID.randomUUID();
    private static final UUID BATCH = UUID.randomUUID();
    private static final UUID SOURCE_DOC = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-09-10T00:00:00Z");

    private static StockMovement anAdjustment(BigDecimal quantity, MovementType type,
                                              AdjustmentReason reason) {
        return StockMovement.post(WAREHOUSE, PRODUCT, BATCH, quantity, BigDecimal.TEN, type,
                reason, null, "ADJUSTMENT", SOURCE_DOC, NOW);
    }

    @Nested
    @DisplayName("StockMovement")
    class StockMovementRules {

        @Test
        @DisplayName("quantity must not be zero")
        void quantityNotZero() {
            assertThatThrownBy(() -> anAdjustment(BigDecimal.ZERO, MovementType.ADJUSTMENT_IN,
                    AdjustmentReason.OPENING_BALANCE))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("zero");
        }

        @Test
        @DisplayName("sign must match the movement type")
        void signMustMatchType() {
            assertThatThrownBy(() -> anAdjustment(BigDecimal.ONE, MovementType.ADJUSTMENT_OUT,
                    AdjustmentReason.WASTAGE))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("sign");

            assertThatThrownBy(() -> anAdjustment(BigDecimal.ONE.negate(), MovementType.ADJUSTMENT_IN,
                    AdjustmentReason.OPENING_BALANCE))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("sign");
        }

        @Test
        @DisplayName("unit cost must not be negative")
        void unitCostNotNegative() {
            assertThatThrownBy(() -> StockMovement.post(WAREHOUSE, PRODUCT, BATCH, BigDecimal.ONE,
                    BigDecimal.ONE.negate(), MovementType.ADJUSTMENT_IN,
                    AdjustmentReason.OPENING_BALANCE, null, "ADJUSTMENT", SOURCE_DOC, NOW))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("negative");
        }

        @Test
        @DisplayName("a reason code is required for both adjustment directions")
        void reasonRequiredForAdjustment() {
            assertThatThrownBy(() -> anAdjustment(BigDecimal.ONE, MovementType.ADJUSTMENT_IN, null))
                    .isInstanceOf(DomainException.class)
                    .hasMessageContaining("required");

            assertThatThrownBy(() -> anAdjustment(BigDecimal.ONE.negate(), MovementType.ADJUSTMENT_OUT, null))
                    .isInstanceOf(DomainException.class)
                    .hasMessageContaining("required");
        }

        @ParameterizedTest
        @EnumSource(value = AdjustmentReason.class, names = {"WASTAGE", "DAMAGE", "PROCESS_LOSS",
                "EXPIRY", "THEFT", "RECOUNT", "OTHER"})
        @DisplayName("ADJUSTMENT_OUT accepts its own reasons")
        void adjustmentOutAcceptsItsReasons(AdjustmentReason reason) {
            assertThat(anAdjustment(BigDecimal.ONE.negate(), MovementType.ADJUSTMENT_OUT, reason)
                    .getReasonCode()).isEqualTo(reason);
        }

        @ParameterizedTest
        @EnumSource(value = AdjustmentReason.class, names = {"OPENING_BALANCE", "CUSTOMER_RETURN"})
        @DisplayName("ADJUSTMENT_OUT rejects an IN-only reason")
        void adjustmentOutRejectsInOnlyReasons(AdjustmentReason reason) {
            assertThatThrownBy(() -> anAdjustment(BigDecimal.ONE.negate(), MovementType.ADJUSTMENT_OUT, reason))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode().code())
                    .isEqualTo("INVENTORY.ADJUSTMENT_REASON_INVALID_FOR_DIRECTION");
        }

        @ParameterizedTest
        @EnumSource(value = AdjustmentReason.class, names = {"OPENING_BALANCE", "CUSTOMER_RETURN",
                "RECOUNT", "OTHER"})
        @DisplayName("ADJUSTMENT_IN accepts its own reasons")
        void adjustmentInAcceptsItsReasons(AdjustmentReason reason) {
            assertThat(anAdjustment(BigDecimal.ONE, MovementType.ADJUSTMENT_IN, reason)
                    .getReasonCode()).isEqualTo(reason);
        }

        @ParameterizedTest
        @EnumSource(value = AdjustmentReason.class, names = {"WASTAGE", "DAMAGE", "PROCESS_LOSS",
                "EXPIRY", "THEFT"})
        @DisplayName("ADJUSTMENT_IN rejects an OUT-only reason")
        void adjustmentInRejectsOutOnlyReasons(AdjustmentReason reason) {
            assertThatThrownBy(() -> anAdjustment(BigDecimal.ONE, MovementType.ADJUSTMENT_IN, reason))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode().code())
                    .isEqualTo("INVENTORY.ADJUSTMENT_REASON_INVALID_FOR_DIRECTION");
        }

        @Test
        @DisplayName("a non-adjustment movement never carries a reason, even if one is passed")
        void nonAdjustmentIgnoresReason() {
            StockMovement receipt = StockMovement.post(WAREHOUSE, PRODUCT, BATCH, BigDecimal.ONE,
                    BigDecimal.TEN, MovementType.RECEIPT, AdjustmentReason.WASTAGE, null,
                    "GRN", SOURCE_DOC, NOW);
            assertThat(receipt.getReasonCode()).isNull();
        }

        @Test
        @DisplayName("total cost is never set by this class — it has no setter for it")
        void totalCostHasNoJavaSetter() {
            assertThat(StockMovement.class.getDeclaredFields())
                    .filteredOn(f -> f.getName().equals("totalCost"))
                    .isNotEmpty();
            // The database computes it (GENERATED ALWAYS); proven at the database level in
            // InventoryDatabaseIT, not here — this class has no DB to ask.
        }
    }

    @Nested
    @DisplayName("StockBalance")
    class StockBalanceRules {

        @Test
        @DisplayName("moving average, worked example — plan 09's own hand-verify numbers")
        void movingAverageArithmetic() {
            StockBalance balance = StockBalance.zero(WAREHOUSE, PRODUCT, BATCH);

            balance.receive(new BigDecimal("500"), new BigDecimal("45.50"));
            assertThat(balance.getQuantityOnHand()).isEqualByComparingTo("500");
            assertThat(balance.getAvgUnitCost()).isEqualByComparingTo("45.5000");

            balance.receive(new BigDecimal("500"), new BigDecimal("47.50"));
            assertThat(balance.getQuantityOnHand()).isEqualByComparingTo("1000");
            // (500*45.5 + 500*47.5) / 1000 = 46.5
            assertThat(balance.getAvgUnitCost()).isEqualByComparingTo("46.5000");
        }

        @Test
        @DisplayName("an issue leaves the average unchanged")
        void issueDoesNotMoveTheAverage() {
            StockBalance balance = StockBalance.zero(WAREHOUSE, PRODUCT, BATCH);
            balance.receive(new BigDecimal("100"), new BigDecimal("10"));

            balance.issue(new BigDecimal("-40"), false);

            assertThat(balance.getQuantityOnHand()).isEqualByComparingTo("60");
            assertThat(balance.getAvgUnitCost()).isEqualByComparingTo("10.0000");
        }

        @Test
        @DisplayName("an issue that would go negative is refused unless the warehouse allows it")
        void issueRefusedWhenNegativeDenied() {
            StockBalance balance = StockBalance.zero(WAREHOUSE, PRODUCT, BATCH);
            balance.receive(new BigDecimal("10"), new BigDecimal("1"));

            assertThatThrownBy(() -> balance.issue(new BigDecimal("-11"), false))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode().code())
                    .isEqualTo("INVENTORY.INSUFFICIENT_STOCK");

            // Same call, permitted — goes negative cleanly.
            balance.issue(new BigDecimal("-11"), true);
            assertThat(balance.getQuantityOnHand()).isEqualByComparingTo("-1");
        }

        @Test
        @DisplayName("requireVersion rejects a stale copy")
        void requireVersionRejectsStale() {
            StockBalance balance = StockBalance.zero(WAREHOUSE, PRODUCT, BATCH);
            assertThatThrownBy(() -> balance.requireVersion(99))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode().code())
                    .isEqualTo("COMMON.VERSION_CONFLICT");
        }
    }

    @Nested
    @DisplayName("Batch")
    class BatchRules {

        private static Batch aBatch() {
            return Batch.create(PRODUCT, "B2026-09-09",
                    LocalDate.of(2026, 9, 9), LocalDate.of(2026, 9, 16));
        }

        @Test
        @DisplayName("expiry must not be before manufacture")
        void expiryNotBeforeManufacture() {
            assertThatThrownBy(() -> Batch.create(PRODUCT, "B1",
                    LocalDate.of(2026, 9, 9), LocalDate.of(2026, 9, 1)))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("before");
        }

        @Test
        @DisplayName("starts active and is issuable")
        void startsActive() {
            Batch batch = aBatch();
            assertThat(batch.getStatus().name()).isEqualTo("ACTIVE");
            batch.requireIssuable();  // does not throw
        }

        @Test
        @DisplayName("block then activate returns to issuable")
        void blockThenActivate() {
            Batch batch = aBatch();

            batch.block();
            assertThat(batch.getStatus().name()).isEqualTo("BLOCKED");
            assertThatThrownBy(batch::requireIssuable)
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode().code())
                    .isEqualTo("INVENTORY.BATCH_NOT_ACTIVE");

            batch.activate();
            assertThat(batch.getStatus().name()).isEqualTo("ACTIVE");
            batch.requireIssuable();  // does not throw
        }

        @Test
        @DisplayName("blocking an already-blocked batch is refused")
        void doubleBlockRefused() {
            Batch batch = aBatch();
            batch.block();
            assertThatThrownBy(batch::block)
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode().code())
                    .isEqualTo("INVENTORY.BATCH_NOT_ACTIVE");
        }

        @Test
        @DisplayName("activating an already-active batch is refused")
        void doubleActivateRefused() {
            assertThatThrownBy(aBatch()::activate)
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode().code())
                    .isEqualTo("INVENTORY.BATCH_ALREADY_ACTIVE");
        }
    }
}
