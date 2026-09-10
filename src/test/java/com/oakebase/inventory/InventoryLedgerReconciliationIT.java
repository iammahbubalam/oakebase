package com.oakebase.inventory;

import com.oakebase.inventory.api.type.AdjustmentReason;
import com.oakebase.inventory.internal.service.InventoryService;
import com.oakebase.inventory.internal.service.command.AdjustStockCommand;
import com.oakebase.inventory.internal.service.command.TransferStockCommand;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Test 2: replay every {@code stock_movement} row and assert the sum per (warehouse, product,
 * batch) equals the {@code stock_balance} the service maintained alongside it. This is the claim
 * that makes {@code stock_balance} a cache rather than a second source of truth (spec §8.2) — if
 * it ever drifts, everything downstream is wrong.
 *
 * <p>The scheduled production version of this same query is the next inventory plan's job; here it
 * runs once, over a deliberately varied set of movements: receipts and issues, tracked and
 * untracked products, several warehouses, and a transfer whose two halves must net to zero across
 * the pair.
 */
@DisplayName("inventory ledger reconciliation")
class InventoryLedgerReconciliationIT extends AbstractIntegrationTest {

    @Autowired
    private InventoryService inventory;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID organization;
    private UUID warehouseA;
    private UUID warehouseB;
    private UUID looseProduct;
    private UUID packetProduct;
    private UUID batch;

    private static String unique(String prefix) {
        return prefix + (System.nanoTime() % 1000000);
    }

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @BeforeEach
    void setUp() {
        organization = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Recon Co') RETURNING id
                """, UUID.class, unique("CO"));
        warehouseA = warehouse();
        warehouseB = warehouse();

        UUID uom = jdbc.queryForObject("""
                INSERT INTO catalog.uom (code, name) VALUES (?, 'Kilogram') RETURNING id
                """, UUID.class, unique("KG"));
        looseProduct = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id)
                VALUES (?, ?, 'Loose Milk', ?) RETURNING id
                """, UUID.class, organization, unique("LM"), uom);
        packetProduct = jdbc.queryForObject("""
                INSERT INTO catalog.product
                    (organization_id, code, name, base_uom_id, is_batch_tracked, shelf_life_days)
                VALUES (?, ?, 'Packet Milk', ?, true, 7) RETURNING id
                """, UUID.class, organization, unique("PM"), uom);
        batch = jdbc.queryForObject("""
                INSERT INTO inventory.batch (product_id, batch_no) VALUES (?, ?) RETURNING id
                """, UUID.class, packetProduct, unique("B"));

        UUID account = TestIdentities.superAdmin(jdbc);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new org.springframework.security.core.userdetails.User(
                                account.toString(), "", List.of()), null, List.of()));
        // The concurrency test's PrincipalResolver route is the faithful one; here the calls only
        // need to pass authorization as a super admin, and AuthorizationService reads the account
        // id from the principal — mirror what OrganizationApiIT's token carries.
        SecurityContextHolder.getContext().setAuthentication(
                authFor(account));
    }

    private static UsernamePasswordAuthenticationToken authFor(UUID account) {
        return new UsernamePasswordAuthenticationToken(account, null, List.of());
    }

    private UUID warehouse() {
        return jdbc.queryForObject("""
                INSERT INTO organization.warehouse (organization_id, code, name)
                VALUES (?, ?, 'Store') RETURNING id
                """, UUID.class, organization, unique("WH"));
    }

    @Test
    @Transactional
    @DisplayName("stock_balance equals the replayed ledger, movement for movement")
    void balancesReconcileWithTheLedger() {
        // A varied history.
        inventory.adjust(new AdjustStockCommand(warehouseA, looseProduct, null,
                new BigDecimal("500"), new BigDecimal("45"), AdjustmentReason.OPENING_BALANCE, null, null));
        inventory.adjust(new AdjustStockCommand(warehouseA, looseProduct, null,
                new BigDecimal("300"), new BigDecimal("47"), AdjustmentReason.OPENING_BALANCE, null, null));
        inventory.adjust(new AdjustStockCommand(warehouseA, looseProduct, null,
                new BigDecimal("-120"), BigDecimal.ZERO, AdjustmentReason.WASTAGE, "spoilage", null));

        inventory.adjust(new AdjustStockCommand(warehouseA, packetProduct, batch,
                new BigDecimal("200"), new BigDecimal("50"), AdjustmentReason.OPENING_BALANCE, null, null));
        inventory.adjust(new AdjustStockCommand(warehouseA, packetProduct, batch,
                new BigDecimal("-15.5"), BigDecimal.ZERO, AdjustmentReason.PROCESS_LOSS, "repack", null));

        inventory.adjust(new AdjustStockCommand(warehouseB, looseProduct, null,
                new BigDecimal("1000"), new BigDecimal("46"), AdjustmentReason.OPENING_BALANCE, null, null));

        inventory.transfer(new TransferStockCommand(looseProduct, null, new BigDecimal("250"),
                warehouseB, warehouseA, null));

        // Replay: SUM(quantity) per triple, from the ledger alone.
        List<Map<String, Object>> replayed = jdbc.queryForList("""
                SELECT warehouse_id, product_id, batch_id, SUM(quantity) AS total
                FROM inventory.stock_movement
                GROUP BY warehouse_id, product_id, batch_id
                """);

        assertThat(replayed).isNotEmpty();
        for (Map<String, Object> row : replayed) {
            BigDecimal replayedTotal = (BigDecimal) row.get("total");
            BigDecimal stored = jdbc.queryForObject("""
                    SELECT quantity_on_hand FROM inventory.stock_balance
                    WHERE warehouse_id = ? AND product_id = ? AND batch_id = ?
                    """, BigDecimal.class,
                    row.get("warehouse_id"), row.get("product_id"), row.get("batch_id"));

            assertThat(stored)
                    .as("balance for %s must equal its replayed ledger sum", row)
                    .isEqualByComparingTo(replayedTotal);
        }

        // And nothing the other way: no balance row without a matching ledger history.
        Integer orphanBalances = jdbc.queryForObject("""
                SELECT count(*) FROM inventory.stock_balance b
                WHERE NOT EXISTS (
                    SELECT 1 FROM inventory.stock_movement m
                    WHERE m.warehouse_id = b.warehouse_id
                      AND m.product_id = b.product_id
                      AND m.batch_id = b.batch_id)
                """, Integer.class);
        assertThat(orphanBalances).isZero();
    }
}
