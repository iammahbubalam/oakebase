package com.oakebase.inventory.internal.service;

import com.oakebase.inventory.api.query.ReservationQuery;
import com.oakebase.inventory.api.query.StockAvailabilityQuery;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.UniqueCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Both scheduled sweeps plan 11 adds — invoked directly, same discipline {@code SessionPruner}'s
 * own package-private test would use: package-private beans with no HTTP surface, called from a
 * same-package test rather than waiting on a real schedule.
 */
@DisplayName("inventory expiry sweeps")
class ReservationSweepIT extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private StockAvailabilityQuery availability;
    @Autowired
    private ReservationQuery reservationQuery;
    @Autowired
    private BatchExpirySweeper batchSweeper;
    @Autowired
    private ReservationExpirySweeper reservationSweeper;

    private UUID organization;
    private UUID warehouse;
    private UUID product;

    private static String unique(String prefix) {
        return UniqueCode.of(prefix);
    }

    /** Before/after delta, not a raw count — audit_log is shared across the whole suite, and a
     *  sweep writes at most one summary row per call regardless of how many rows it expired. */
    private int auditRowCount(String action) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM platform.audit_log WHERE action = ?", Integer.class, action);
    }

    @BeforeEach
    void seed() {
        organization = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Sweep Co') RETURNING id
                """, UUID.class, unique("SO"));
        warehouse = jdbc.queryForObject("""
                INSERT INTO organization.warehouse (organization_id, code, name)
                VALUES (?, ?, 'Store') RETURNING id
                """, UUID.class, organization, unique("WH"));
        UUID uom = jdbc.queryForObject("""
                INSERT INTO catalog.uom (code, name) VALUES (?, 'Kilogram') RETURNING id
                """, UUID.class, unique("KG"));
        product = jdbc.queryForObject("""
                INSERT INTO catalog.product
                    (organization_id, code, name, base_uom_id, is_batch_tracked, shelf_life_days)
                VALUES (?, ?, 'Milk', ?, true, 7) RETURNING id
                """, UUID.class, organization, unique("MILK"), uom);
    }

    @Test
    @DisplayName("an ACTIVE batch past its expires_on becomes EXPIRED")
    void activeBatchPastExpiryIsSwept() {
        UUID batch = jdbc.queryForObject("""
                INSERT INTO inventory.batch (product_id, batch_no, expires_on)
                VALUES (?, ?, ?) RETURNING id
                """, UUID.class, product, unique("B"), LocalDate.now().minusDays(1));

        int before = auditRowCount("INVENTORY.BATCHES_EXPIRED");
        batchSweeper.sweep();

        String status = jdbc.queryForObject(
                "SELECT status FROM inventory.batch WHERE id = ?", String.class, batch);
        assertThat(status).isEqualTo("EXPIRED");
        assertThat(auditRowCount("INVENTORY.BATCHES_EXPIRED")).isEqualTo(before + 1);
    }

    @Test
    @DisplayName("a BLOCKED batch past its expires_on is left BLOCKED, not silently EXPIRED")
    void blockedBatchIsLeftAlone() {
        UUID batch = jdbc.queryForObject("""
                INSERT INTO inventory.batch (product_id, batch_no, expires_on, status)
                VALUES (?, ?, ?, 'BLOCKED') RETURNING id
                """, UUID.class, product, unique("B"), LocalDate.now().minusDays(1));

        batchSweeper.sweep();

        String status = jdbc.queryForObject(
                "SELECT status FROM inventory.batch WHERE id = ?", String.class, batch);
        assertThat(status).isEqualTo("BLOCKED");
    }

    @Test
    @DisplayName("a batch not yet past its expires_on is untouched")
    void batchNotYetExpiredIsUntouched() {
        UUID batch = jdbc.queryForObject("""
                INSERT INTO inventory.batch (product_id, batch_no, expires_on)
                VALUES (?, ?, ?) RETURNING id
                """, UUID.class, product, unique("B"), LocalDate.now().plusDays(5));

        batchSweeper.sweep();

        String status = jdbc.queryForObject(
                "SELECT status FROM inventory.batch WHERE id = ?", String.class, batch);
        assertThat(status).isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("an ACTIVE reservation past expires_at becomes EXPIRED and gives quantity_reserved back")
    void activeReservationPastExpiryIsSweptAndBalanceReleased() {
        jdbc.update("""
                INSERT INTO inventory.stock_balance (warehouse_id, product_id, quantity_on_hand, quantity_reserved)
                VALUES (?, ?, 100, 40)
                """, warehouse, product);
        UUID reservation = jdbc.queryForObject("""
                INSERT INTO inventory.stock_reservation
                    (warehouse_id, product_id, quantity, source_doc_type, source_doc_id,
                     source_doc_line_id, expires_at)
                VALUES (?, ?, 40, 'SALES_ORDER', ?, ?, ?) RETURNING id
                """, UUID.class, warehouse, product, UUID.randomUUID(), UUID.randomUUID(),
                Timestamp.from(Instant.now().minusSeconds(60)));

        int before = auditRowCount("INVENTORY.RESERVATIONS_EXPIRED");
        reservationSweeper.sweep();

        String status = jdbc.queryForObject(
                "SELECT status FROM inventory.stock_reservation WHERE id = ?", String.class, reservation);
        assertThat(status).isEqualTo("EXPIRED");
        assertThat(availability.available(warehouse, product, null)).isEqualByComparingTo("100");
        assertThat(auditRowCount("INVENTORY.RESERVATIONS_EXPIRED")).isEqualTo(before + 1);
    }

    @Test
    @DisplayName("a reservation not yet past expires_at is untouched")
    void reservationNotYetExpiredIsUntouched() {
        jdbc.update("""
                INSERT INTO inventory.stock_balance (warehouse_id, product_id, quantity_on_hand, quantity_reserved)
                VALUES (?, ?, 100, 40)
                """, warehouse, product);
        UUID reservation = jdbc.queryForObject("""
                INSERT INTO inventory.stock_reservation
                    (warehouse_id, product_id, quantity, source_doc_type, source_doc_id,
                     source_doc_line_id, expires_at)
                VALUES (?, ?, 40, 'SALES_ORDER', ?, ?, ?) RETURNING id
                """, UUID.class, warehouse, product, UUID.randomUUID(), UUID.randomUUID(),
                Timestamp.from(Instant.now().plusSeconds(3600)));

        reservationSweeper.sweep();

        String status = jdbc.queryForObject(
                "SELECT status FROM inventory.stock_reservation WHERE id = ?", String.class, reservation);
        assertThat(status).isEqualTo("ACTIVE");
        assertThat(availability.available(warehouse, product, null)).isEqualByComparingTo("60");
    }

    @Test
    @DisplayName("a sweep with nothing due is a safe no-op")
    void sweepsWithNothingDueAreNoOps() {
        batchSweeper.sweep();
        reservationSweeper.sweep();
        // Reaching here without throwing is the assertion.
    }

    @Test
    @DisplayName("a batch expiring under an open reservation surfaces it via findActiveByBatch, not stranding it silently")
    void batchExpirySweepSurfacesStrandedReservation() {
        UUID batch = jdbc.queryForObject("""
                INSERT INTO inventory.batch (product_id, batch_no, expires_on)
                VALUES (?, ?, ?) RETURNING id
                """, UUID.class, product, unique("B"), LocalDate.now().minusDays(1));
        jdbc.update("""
                INSERT INTO inventory.stock_balance (warehouse_id, product_id, batch_id, quantity_on_hand, quantity_reserved)
                VALUES (?, ?, ?, 100, 10)
                """, warehouse, product, batch);
        jdbc.update("""
                INSERT INTO inventory.stock_reservation
                    (warehouse_id, product_id, batch_id, quantity, source_doc_type, source_doc_id,
                     source_doc_line_id, expires_at)
                VALUES (?, ?, ?, 10, 'SALES_ORDER', ?, ?, now() + interval '30 days')
                """, warehouse, product, batch, UUID.randomUUID(), UUID.randomUUID());

        int before = auditRowCount("INVENTORY.BATCHES_EXPIRED");
        batchSweeper.sweep();

        assertThat(jdbc.queryForObject(
                "SELECT status FROM inventory.batch WHERE id = ?", String.class, batch))
                .isEqualTo("EXPIRED");
        assertThat(reservationQuery.findActiveByBatch(batch)).hasSize(1);
        assertThat(before).isLessThan(auditRowCount("INVENTORY.BATCHES_EXPIRED"));
        Integer stranded = jdbc.queryForObject("""
                SELECT (after_state->>'strandedReservations')::int FROM platform.audit_log
                WHERE action = 'INVENTORY.BATCHES_EXPIRED' ORDER BY occurred_at DESC LIMIT 1
                """, Integer.class);
        assertThat(stranded).isGreaterThanOrEqualTo(1);
    }
}
