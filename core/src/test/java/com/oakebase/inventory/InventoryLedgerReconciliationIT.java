package com.oakebase.inventory;

import com.oakebase.inventory.api.type.AdjustmentReason;
import com.oakebase.inventory.internal.service.InventoryService;
import com.oakebase.inventory.internal.service.StockTransferService;
import com.oakebase.inventory.internal.service.command.AdjustStockCommand;
import com.oakebase.inventory.internal.service.command.TransferStockCommand;
import com.oakebase.platform.api.security.PrincipalResolver;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import com.oakebase.support.UniqueCode;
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
 * Test 2: replay every {@code stock_movement} row and assert the sum per (stock location, product,
 * batch) equals the {@code stock_balance} the service maintained alongside it. This is the claim
 * that makes {@code stock_balance} a cache rather than a second source of truth (spec §8.2) — if
 * it ever drifts, everything downstream is wrong.
 *
 * <p>The scheduled production version of this same query is the next inventory plan's job; here it
 * runs once, over a deliberately varied set of movements: receipts and issues, tracked and
 * untracked products, several stock locations, and a transfer whose two halves must net to zero across
 * the pair.
 */
@DisplayName("inventory ledger reconciliation")
class InventoryLedgerReconciliationIT extends AbstractIntegrationTest {

    @Autowired
    private InventoryService inventory;

    @Autowired
    private StockTransferService transfers;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private List<PrincipalResolver> resolvers;

    private UUID organization;
    private UUID transit;
    private UUID stockLocationA;
    private UUID stockLocationB;
    private UUID looseProduct;
    private UUID packetProduct;
    private UUID batch;

    private static String unique(String prefix) {
        return UniqueCode.of(prefix);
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
        TestIdentities.withBooks(jdbc, organization);
        transit = TestIdentities.transitLocation(jdbc, organization);
        stockLocationA = stockLocation();
        stockLocationB = stockLocation();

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
        Object principal = resolvers.stream()
                .filter(r -> r.type() == PrincipalType.STAFF)
                .findFirst().orElseThrow()
                .resolve(account).orElseThrow();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, List.of()));
    }

    private UUID stockLocation() {
        return TestIdentities.locationOf(jdbc, "WAREHOUSE", organization, unique("WH"), "Store", null, false);
    }

    @Test
    @Transactional
    @DisplayName("stock_balance equals the replayed ledger, movement for movement")
    void balancesReconcileWithTheLedger() {
        // A varied history.
        adjust(stockLocationA, looseProduct, null, "500", "45", AdjustmentReason.OPENING_BALANCE, null);
        adjust(stockLocationA, looseProduct, null, "300", "47", AdjustmentReason.OPENING_BALANCE, null);
        adjust(stockLocationA, looseProduct, null, "-120", "0", AdjustmentReason.WASTAGE, "spoilage");

        adjust(stockLocationA, packetProduct, batch, "200", "50", AdjustmentReason.OPENING_BALANCE, null);
        adjust(stockLocationA, packetProduct, batch, "-15.5", "0", AdjustmentReason.PROCESS_LOSS, "repack");

        adjust(stockLocationB, looseProduct, null, "1000", "46", AdjustmentReason.OPENING_BALANCE, null);

        transfers.transfer(UUID.randomUUID().toString(), new TransferStockCommand(
                looseProduct, null, new BigDecimal("250"), stockLocationB, stockLocationA, null));

        // Replay: SUM(quantity) per triple, from the ledger alone — scoped to the ids this test
        // seeded, so a raw movement another class committed to the shared container cannot make
        // the assertion pass or fail for a reason this test did not set up.
        List<Map<String, Object>> replayed = jdbc.queryForList("""
                SELECT location_id, product_id, batch_id, SUM(quantity) AS total
                FROM inventory.stock_movement
                WHERE location_id IN (?, ?, ?)
                GROUP BY location_id, product_id, batch_id
                """, stockLocationA, stockLocationB, transit);

        assertThat(replayed).isNotEmpty();
        // The instant transfer went out through the in-transit stock location and came back out of it: the
        // ledger replays to nothing there, and so does its balance.
        assertThat(jdbc.queryForObject("SELECT COALESCE(SUM(quantity_on_hand), 0) FROM inventory.stock_balance WHERE location_id = ?",
                BigDecimal.class, transit)).isEqualByComparingTo("0");
        for (Map<String, Object> row : replayed) {
            BigDecimal replayedTotal = (BigDecimal) row.get("total");
            BigDecimal stored = jdbc.queryForObject("""
                    SELECT quantity_on_hand FROM inventory.stock_balance
                    WHERE location_id = ? AND product_id = ? AND batch_id = ?
                    """, BigDecimal.class,
                    row.get("location_id"), row.get("product_id"), row.get("batch_id"));

            assertThat(stored)
                    .as("balance for %s must equal its replayed ledger sum", row)
                    .isEqualByComparingTo(replayedTotal);
        }

        // And nothing the other way, again scoped: no balance row for these stock locations without a
        // matching ledger history.
        Integer orphanBalances = jdbc.queryForObject("""
                SELECT count(*) FROM inventory.stock_balance b
                WHERE b.location_id IN (?, ?)
                  AND NOT EXISTS (
                    SELECT 1 FROM inventory.stock_movement m
                    WHERE m.location_id = b.location_id
                      AND m.product_id = b.product_id
                      AND m.batch_id = b.batch_id)
                """, Integer.class, stockLocationA, stockLocationB);
        assertThat(orphanBalances).isZero();
    }

    private void adjust(UUID stockLocation, UUID product, UUID batchId, String quantity, String unitCost,
                        AdjustmentReason reason, String detail) {
        inventory.adjust(UUID.randomUUID().toString(), new AdjustStockCommand(
                stockLocation, product, batchId, new BigDecimal(quantity), new BigDecimal(unitCost),
                reason, detail, null));
    }
}
