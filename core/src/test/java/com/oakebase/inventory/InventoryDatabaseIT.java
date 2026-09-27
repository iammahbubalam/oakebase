package com.oakebase.inventory;

import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.UniqueCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The half of every belt-and-braces invariant the database owns — proven by raw SQL that bypasses
 * the aggregate entirely, the same discipline {@code BaselineMigrationIT} and {@code catalog}'s
 * {@code product_shelf_life_required_if_tracked} test already established.
 *
 * <p>Test 7 (immutability) lives here: {@code stock_movement} carries the same
 * {@code platform.forbid_mutation()} trigger that already protects {@code audit_log}.
 */
@DisplayName("inventory database constraints")
class InventoryDatabaseIT extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    private UUID warehouse;
    private UUID product;

    private static String unique(String prefix) {
        return UniqueCode.of(prefix);
    }

    @BeforeEach
    void seed() {
        UUID organization = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'DB Co') RETURNING id
                """, UUID.class, unique("CO"));
        warehouse = jdbc.queryForObject("""
                INSERT INTO organization.warehouse (organization_id, code, name)
                VALUES (?, ?, 'Store') RETURNING id
                """, UUID.class, organization, unique("WH"));
        UUID uom = jdbc.queryForObject("""
                INSERT INTO catalog.uom (code, name) VALUES (?, 'Kilogram') RETURNING id
                """, UUID.class, unique("KG"));
        product = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id)
                VALUES (?, ?, 'Milk', ?) RETURNING id
                """, UUID.class, organization, unique("MILK"), uom);
    }

    private UUID insertMovement(String type, String quantity, String reasonCode) {
        return jdbc.queryForObject("""
                INSERT INTO inventory.stock_movement
                    (warehouse_id, product_id, quantity, unit_cost, movement_type, reason_code,
                     source_doc_type, source_doc_id, occurred_at)
                VALUES (?, ?, CAST(? AS numeric), 5, ?, ?, 'TEST', gen_random_uuid(), now())
                RETURNING id
                """, UUID.class, warehouse, product, quantity, type, reasonCode);
    }

    // ---------------------------------------------------------------- test 7: immutability

    @Test
    @DisplayName("stock_movement rejects UPDATE and DELETE")
    void stockMovementIsAppendOnly() {
        UUID id = insertMovement("RECEIPT", "10", null);

        assertThatThrownBy(() -> jdbc.update(
                "UPDATE inventory.stock_movement SET quantity = 999 WHERE id = ?", id))
                .hasMessageContaining("append-only");

        assertThatThrownBy(() -> jdbc.update(
                "DELETE FROM inventory.stock_movement WHERE id = ?", id))
                .hasMessageContaining("append-only");

        Integer surviving = jdbc.queryForObject(
                "SELECT count(*) FROM inventory.stock_movement WHERE id = ?", Integer.class, id);
        assertThat(surviving).isEqualTo(1);
    }

    @Test
    @DisplayName("total_cost is generated, not writable — quantity * unit_cost, always")
    void totalCostIsGenerated() {
        UUID id = insertMovement("ADJUSTMENT_IN", "3", "OPENING_BALANCE");
        java.math.BigDecimal totalCost = jdbc.queryForObject(
                "SELECT total_cost FROM inventory.stock_movement WHERE id = ?",
                java.math.BigDecimal.class, id);
        assertThat(totalCost).isEqualByComparingTo("15.0000");
    }

    // ---------------------------------------------------------------- CHECK constraints

    @Test
    @DisplayName("a zero quantity is refused")
    void zeroQuantityRefused() {
        assertThatThrownBy(() -> insertMovement("ADJUSTMENT_IN", "0", "OPENING_BALANCE"))
                .hasMessageContaining("stock_movement_quantity_not_zero");
    }

    @Test
    @DisplayName("a sign that does not match the movement type is refused")
    void signMustMatchType() {
        assertThatThrownBy(() -> insertMovement("RECEIPT", "-10", null))
                .hasMessageContaining("stock_movement_sign_matches_type");
        assertThatThrownBy(() -> insertMovement("ISSUE", "10", null))
                .hasMessageContaining("stock_movement_sign_matches_type");
    }

    @Test
    @DisplayName("an adjustment with no reason code is refused")
    void adjustmentRequiresReasonCode() {
        assertThatThrownBy(() -> insertMovement("ADJUSTMENT_IN", "10", null))
                .hasMessageContaining("stock_movement_reason_code_required_for_adjustment");
        assertThatThrownBy(() -> insertMovement("ADJUSTMENT_OUT", "-10", null))
                .hasMessageContaining("stock_movement_reason_code_required_for_adjustment");
    }

    @Test
    @DisplayName("a reason code from the wrong direction is refused")
    void reasonCodeMustMatchDirection() {
        assertThatThrownBy(() -> insertMovement("ADJUSTMENT_IN", "10", "WASTAGE"))
                .hasMessageContaining("stock_movement_reason_code_matches_direction");
        assertThatThrownBy(() -> insertMovement("ADJUSTMENT_OUT", "-10", "OPENING_BALANCE"))
                .hasMessageContaining("stock_movement_reason_code_matches_direction");
    }

    @Test
    @DisplayName("an unknown reason code string is refused")
    void unknownReasonCodeRefused() {
        // Two constraints both reject it — the master whitelist (stock_movement_reason_code_valid)
        // and the direction check (…_matches_direction, since "NONSENSE" is in neither direction's
        // list). Postgres does not promise which fires first, so this asserts the shared prefix.
        assertThatThrownBy(() -> insertMovement("ADJUSTMENT_IN", "10", "NONSENSE"))
                .hasMessageContaining("stock_movement_reason_code");
    }

    @Test
    @DisplayName("a negative unit cost is refused")
    void negativeUnitCostRefused() {
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO inventory.stock_movement
                    (warehouse_id, product_id, quantity, unit_cost, movement_type,
                     source_doc_type, source_doc_id, occurred_at)
                VALUES (?, ?, 10, -1, 'RECEIPT', 'TEST', gen_random_uuid(), now())
                """, warehouse, product))
                .hasMessageContaining("stock_movement_unit_cost_not_negative");
    }

    @Test
    @DisplayName("stock_balance total_value is generated from on-hand * avg cost")
    void stockBalanceTotalValueIsGenerated() {
        jdbc.update("""
                INSERT INTO inventory.stock_balance
                    (warehouse_id, product_id, quantity_on_hand, avg_unit_cost)
                VALUES (?, ?, 40, 12.5)
                """, warehouse, product);
        java.math.BigDecimal totalValue = jdbc.queryForObject("""
                SELECT total_value FROM inventory.stock_balance
                WHERE warehouse_id = ? AND product_id = ?
                """, java.math.BigDecimal.class, warehouse, product);
        assertThat(totalValue).isEqualByComparingTo("500.0000");
    }

    @Test
    @DisplayName("stock_balance no longer refuses reserved exceeding on-hand at the database — plan 11")
    void reservedExceedingOnHandIsNoLongerADatabaseRefusal() {
        // stock_balance_reserved_not_exceeding_on_hand (V9) was dropped by V11: the moment
        // quantity_reserved is genuinely written, this CHECK refused consume() itself (reserved
        // must drop before or atomically with the on-hand decrease it accompanies) and any ordinary
        // wastage/damage adjustment on a product with an open order — proven live during plan 11's
        // design review. Since plan 17 reserved may legitimately exceed on-hand (a loss or a receipt
        // reversal leaves holds untouched); a new hold still never exceeds what is on hand
        // (ReservationService.reserve()), and unreserved issues keep StockBalance.issue()'s floor.
        int inserted = jdbc.update("""
                INSERT INTO inventory.stock_balance
                    (warehouse_id, product_id, quantity_on_hand, quantity_reserved)
                VALUES (?, ?, 10, 20)
                """, warehouse, product);
        assertThat(inserted).isEqualTo(1);
    }

    @Test
    @DisplayName("a negative on-hand with zero reserved is permitted — the warehouse's own negative-stock policy")
    void negativeOnHandPermittedWhenNothingReserved() {
        int inserted = jdbc.update("""
                INSERT INTO inventory.stock_balance
                    (warehouse_id, product_id, quantity_on_hand, quantity_reserved)
                VALUES (?, ?, -5, 0)
                """, warehouse, product);
        assertThat(inserted).isEqualTo(1);
    }

    @Test
    @DisplayName("stock_balance still refuses a negative quantity_reserved")
    void reservedNotNegative() {
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO inventory.stock_balance
                    (warehouse_id, product_id, quantity_on_hand, quantity_reserved)
                VALUES (?, ?, 10, -1)
                """, warehouse, product))
                .hasMessageContaining("stock_balance_reserved_not_negative");
    }

    @Test
    @DisplayName("a batch's expiry may not precede its manufacture date")
    void batchExpiryNotBeforeManufacture() {
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO inventory.batch (product_id, batch_no, manufactured_on, expires_on)
                VALUES (?, ?, '2026-09-10', '2026-09-01')
                """, product, unique("B")))
                .hasMessageContaining("batch_expiry_not_before_manufacture");
    }
}
