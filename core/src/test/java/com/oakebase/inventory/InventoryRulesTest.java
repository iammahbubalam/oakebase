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
 * <p>{@code Batch}'s {@code EXPIRED}-is-terminal locations are deliberately not exercised here:
 * nothing in this slice can put a batch into {@code EXPIRED} (that transition is a scheduled job,
 * next plan) — a test built by seeding the field reflectively would prove the location compiles, not
 * that it is reachable the way the system actually reaches it. {@code InventoryApiIT} seeds an
 * {@code EXPIRED} row with raw SQL instead, the same "state the aggregate cannot produce yet" case
 * {@code LocationApiIT} already handles by seeding an archived location directly.
 */
@DisplayName("inventory aggregates")
class InventoryRulesTest {

    private static final UUID STOCK_LOCATION = UUID.randomUUID();
    private static final UUID PRODUCT = UUID.randomUUID();
    private static final UUID BATCH = UUID.randomUUID();
    private static final UUID SOURCE_DOC = UUID.randomUUID();
    private static final UUID ACTOR = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-09-10T00:00:00Z");

    private static StockMovement anAdjustment(BigDecimal quantity, MovementType type,
                                              AdjustmentReason reason) {
        return StockMovement.post(STOCK_LOCATION, null, PRODUCT, BATCH, quantity, BigDecimal.TEN, type,
                reason, null, "ADJUSTMENT", SOURCE_DOC, NOW, ACTOR);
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
            assertThatThrownBy(() -> StockMovement.post(STOCK_LOCATION, null, PRODUCT, BATCH, BigDecimal.ONE,
                    BigDecimal.ONE.negate(), MovementType.ADJUSTMENT_IN,
                    AdjustmentReason.OPENING_BALANCE, null, "ADJUSTMENT", SOURCE_DOC, NOW, ACTOR))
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
            StockMovement receipt = StockMovement.post(STOCK_LOCATION, null, PRODUCT, BATCH, BigDecimal.ONE,
                    BigDecimal.TEN, MovementType.RECEIPT, AdjustmentReason.WASTAGE, null,
                    "GRN", SOURCE_DOC, NOW, ACTOR);
            assertThat(receipt.getReasonCode()).isNull();
        }

        @Test
        @DisplayName("nothing on this class can mutate a posted movement — no setter of any kind")
        void noSetters() {
            assertThat(StockMovement.class.getDeclaredMethods())
                    .as("an append-only row must expose no way to change a field after construction")
                    .noneMatch(m -> m.getName().startsWith("set"));
            // total_cost specifically is a GENERATED ALWAYS column — proven at the database in
            // InventoryDatabaseIT.totalCostIsGenerated; this class has no DB to ask.
        }
    }

    @Nested
    @DisplayName("StockBalance")
    class StockBalanceRules {

        @Test
        @DisplayName("moving average, worked example — plan 09's own hand-verify numbers")
        void movingAverageArithmetic() {
            StockBalance balance = StockBalance.zero(STOCK_LOCATION, PRODUCT, BATCH);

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
            StockBalance balance = StockBalance.zero(STOCK_LOCATION, PRODUCT, BATCH);
            balance.receive(new BigDecimal("100"), new BigDecimal("10"));

            balance.issue(new BigDecimal("-40"), false);

            assertThat(balance.getQuantityOnHand()).isEqualByComparingTo("60");
            assertThat(balance.getAvgUnitCost()).isEqualByComparingTo("10.0000");
        }

        @Test
        @DisplayName("an issue that would go negative is refused unless the stock location allows it")
        void issueRefusedWhenNegativeDenied() {
            StockBalance balance = StockBalance.zero(STOCK_LOCATION, PRODUCT, BATCH);
            balance.receive(new BigDecimal("10"), new BigDecimal("1"));

            assertThatThrownBy(() -> balance.issue(new BigDecimal("-11"), false))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode().code())
                    .isEqualTo("INVENTORY.INSUFFICIENT_STOCK");

            // Same call, permitted — goes negative cleanly.
            balance.issue(new BigDecimal("-11"), true);
            assertThat(balance.getQuantityOnHand()).isEqualByComparingTo("-1");
        }

        private static StockBalance tenOnHandAllReserved() {
            StockBalance balance = StockBalance.zero(STOCK_LOCATION, PRODUCT, BATCH);
            balance.receive(new BigDecimal("10"), new BigDecimal("1"));
            balance.addReservation(new BigDecimal("10"));
            return balance;
        }

        @Test
        @DisplayName("plan 17: a recorded loss may drop on-hand below what's reserved; the hold is left untouched")
        void lossMayGoBelowReserved() {
            StockBalance balance = tenOnHandAllReserved();

            balance.issueBelowReserved(new BigDecimal("-3"), false);

            assertThat(balance.getQuantityOnHand()).isEqualByComparingTo("7");
            assertThat(balance.getQuantityReserved()).isEqualByComparingTo("10");
        }

        @Test
        @DisplayName("plan 17: a recorded loss still may not go below zero when the stock location denies it")
        void lossStillRespectsNegativePolicy() {
            StockBalance balance = tenOnHandAllReserved();

            assertThatThrownBy(() -> balance.issueBelowReserved(new BigDecimal("-11"), false))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode().code())
                    .isEqualTo("INVENTORY.INSUFFICIENT_STOCK");
            balance.issueBelowReserved(new BigDecimal("-11"), true);
            assertThat(balance.getQuantityOnHand()).isEqualByComparingTo("-1");
        }

        @Test
        @DisplayName("plan 17: an unreserved issue (transfer-out, ledger issue) still may not eat into a hold")
        void issueStillRespectsTheReservedFloor() {
            StockBalance balance = tenOnHandAllReserved();

            assertThatThrownBy(() -> balance.issue(new BigDecimal("-1"), true))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode().code())
                    .isEqualTo("INVENTORY.INSUFFICIENT_STOCK");
        }

        @Test
        @DisplayName("plan 17: after a loss, consuming the full hold may not drive a deny-negative stock location below zero")
        void consumeReservationRespectsNegativePolicyAfterALoss() {
            StockBalance balance = tenOnHandAllReserved();
            balance.issueBelowReserved(new BigDecimal("-3"), false);

            assertThatThrownBy(() -> balance.consumeReservation(new BigDecimal("10"), false))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode().code())
                    .isEqualTo("INVENTORY.INSUFFICIENT_STOCK");
            assertThat(balance.getQuantityOnHand()).as("refused, nothing changed").isEqualByComparingTo("7");
            assertThat(balance.getQuantityReserved()).isEqualByComparingTo("10");

            balance.consumeReservation(new BigDecimal("7"), false);
            assertThat(balance.getQuantityOnHand()).isEqualByComparingTo("0");
            assertThat(balance.getQuantityReserved()).isEqualByComparingTo("3");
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
