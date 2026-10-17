package com.oakebase.inventory;

import com.oakebase.inventory.api.command.ConsumeReservationCommand;
import com.oakebase.inventory.api.command.PostMovementCommand;
import com.oakebase.inventory.api.command.ReservationService;
import com.oakebase.inventory.api.command.ReserveStockCommand;
import com.oakebase.inventory.api.command.StockLedger;
import com.oakebase.inventory.api.query.ReservationQuery;
import com.oakebase.inventory.api.query.StockAvailabilityQuery;
import com.oakebase.inventory.api.type.AdjustmentReason;
import com.oakebase.inventory.api.type.MovementType;
import com.oakebase.inventory.api.type.ReservationStatus;
import com.oakebase.inventory.api.view.StockMovementView;
import com.oakebase.inventory.api.view.StockReservationListView;
import com.oakebase.inventory.api.view.StockReservationView;
import com.oakebase.inventory.internal.service.InventoryService;
import com.oakebase.inventory.internal.service.ReservationServiceImpl;
import com.oakebase.inventory.internal.service.command.AdjustStockCommand;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.security.PrincipalResolver;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.web.CursorPage;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The contract {@code sales} will actually call, through {@code inventory.api} — plan 11.
 * Same discipline as {@code InventoryPublishedApiIT}: seeded with raw SQL, never through the
 * services under test.
 */
@DisplayName("reservation published API")
class ReservationPublishedApiIT extends AbstractIntegrationTest {

    @Autowired
    private ReservationService reservationService;
    @Autowired
    private ReservationQuery reservationQuery;
    @Autowired
    private StockLedger ledger;
    @Autowired
    private StockAvailabilityQuery availability;
    @Autowired
    private ReservationServiceImpl reservationServiceImpl;
    @Autowired
    private com.oakebase.inventory.internal.service.BatchService batchService;
    @Autowired
    private InventoryService inventoryService;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private List<PrincipalResolver> resolvers;
    @Autowired
    private DataSource dataSource;
    @Autowired
    private PlatformTransactionManager txManager;

    private UUID organization;
    private UUID stockLocation;
    private UUID untrackedProduct;
    private UUID trackedProduct;
    private UUID nearBatch;
    private UUID farBatch;
    private UUID blockedBatch;

    private static String unique(String prefix) {
        return UniqueCode.of(prefix);
    }

    @BeforeEach
    void seed() {
        organization = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Reservation Co')
                RETURNING id
                """, UUID.class, unique("RO"));
        TestIdentities.withBooks(jdbc, organization);

        stockLocation = TestIdentities.locationOf(jdbc, "WAREHOUSE", organization, unique("WH"), "Main Store", null, false);

        UUID uom = jdbc.queryForObject("""
                INSERT INTO catalog.uom (code, name) VALUES (?, 'Kilogram') RETURNING id
                """, UUID.class, unique("KG"));

        untrackedProduct = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id)
                VALUES (?, ?, 'Loose Milk', ?) RETURNING id
                """, UUID.class, organization, unique("MILK"), uom);

        trackedProduct = jdbc.queryForObject("""
                INSERT INTO catalog.product
                    (organization_id, code, name, base_uom_id, is_batch_tracked, shelf_life_days)
                VALUES (?, ?, 'Packeted Milk', ?, true, 7) RETURNING id
                """, UUID.class, organization, unique("PMILK"), uom);

        nearBatch = jdbc.queryForObject("""
                INSERT INTO inventory.batch (product_id, batch_no, expires_on)
                VALUES (?, ?, ?) RETURNING id
                """, UUID.class, trackedProduct, unique("NEAR"), LocalDate.now().plusDays(2));
        farBatch = jdbc.queryForObject("""
                INSERT INTO inventory.batch (product_id, batch_no, expires_on)
                VALUES (?, ?, ?) RETURNING id
                """, UUID.class, trackedProduct, unique("FAR"), LocalDate.now().plusDays(20));
        blockedBatch = jdbc.queryForObject("""
                INSERT INTO inventory.batch (product_id, batch_no, expires_on, status)
                VALUES (?, ?, ?, 'BLOCKED') RETURNING id
                """, UUID.class, trackedProduct, unique("BLK"), LocalDate.now().plusDays(1));

        Object principal = resolvers.stream()
                .filter(r -> r.type() == PrincipalType.STAFF)
                .findFirst().orElseThrow()
                .resolve(TestIdentities.superAdmin(jdbc)).orElseThrow();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, List.of()));
    }

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    private void receive(UUID productId, UUID batchId, String quantity) {
        ledger.post(new PostMovementCommand(stockLocation, productId, batchId, new BigDecimal(quantity),
                BigDecimal.TEN, MovementType.RECEIPT, "GRN", UUID.randomUUID(), Instant.now()));
    }

    private ReserveStockCommand reserveCommand(UUID productId, UUID batchId, String quantity,
                                               UUID sourceDocId, UUID lineId) {
        return new ReserveStockCommand(stockLocation, productId, batchId, new BigDecimal(quantity),
                "SALES_ORDER", sourceDocId, lineId, Instant.now().plus(1, ChronoUnit.DAYS));
    }

    // ---------------------------------------------------------------- reserve

    @Test
    @DisplayName("reserve against an untracked product holds one row against the nil batch")
    void reserveUntrackedProduct() {
        receive(untrackedProduct, null, "100");
        List<StockReservationView> held = reservationService.reserve(
                reserveCommand(untrackedProduct, null, "40", UUID.randomUUID(), UUID.randomUUID()));

        assertThat(held).hasSize(1);
        assertThat(held.get(0).batchId()).isNull();
        assertThat(held.get(0).quantity()).isEqualByComparingTo("40");
        assertThat(held.get(0).status()).isEqualTo(ReservationStatus.ACTIVE);
        assertThat(availability.onHand(stockLocation, untrackedProduct, null)).isEqualByComparingTo("100");
        assertThat(availability.available(stockLocation, untrackedProduct, null)).isEqualByComparingTo("60");
    }

    @Test
    @DisplayName("FEFO picks the earliest-expiry batch first")
    void fefoPicksEarliestExpiryFirst() {
        receive(trackedProduct, nearBatch, "100");
        receive(trackedProduct, farBatch, "100");

        List<StockReservationView> held = reservationService.reserve(
                reserveCommand(trackedProduct, null, "60", UUID.randomUUID(), UUID.randomUUID()));

        assertThat(held).hasSize(1);
        assertThat(held.get(0).batchId()).isEqualTo(nearBatch);
    }

    @Test
    @DisplayName("FEFO splits across two batches when the first is insufficient, in one call")
    void fefoSplitsAcrossBatches() {
        receive(trackedProduct, nearBatch, "60");
        receive(trackedProduct, farBatch, "400");

        List<StockReservationView> held = reservationService.reserve(
                reserveCommand(trackedProduct, null, "460", UUID.randomUUID(), UUID.randomUUID()));

        assertThat(held).hasSize(2);
        assertThat(held).anySatisfy(r -> {
            assertThat(r.batchId()).isEqualTo(nearBatch);
            assertThat(r.quantity()).isEqualByComparingTo("60");
        });
        assertThat(held).anySatisfy(r -> {
            assertThat(r.batchId()).isEqualTo(farBatch);
            assertThat(r.quantity()).isEqualByComparingTo("400");
        });
    }

    @Test
    @DisplayName("FEFO skips a batch whose expiry is before the reservation's own expiresAt")
    void fefoSkipsBatchExpiringBeforeTheHoldIsDue() {
        receive(trackedProduct, nearBatch, "100");
        receive(trackedProduct, farBatch, "100");

        // nearBatch expires in 2 days; ask for a hold due in 10 days — nearBatch cannot cover it.
        ReserveStockCommand command = new ReserveStockCommand(stockLocation, trackedProduct, null,
                new BigDecimal("50"), "SALES_ORDER", UUID.randomUUID(), UUID.randomUUID(),
                Instant.now().plus(10, ChronoUnit.DAYS));

        List<StockReservationView> held = reservationService.reserve(command);
        assertThat(held).hasSize(1);
        assertThat(held.get(0).batchId()).isEqualTo(farBatch);
    }

    @Test
    @DisplayName("FEFO skips BLOCKED and EXPIRED batches even when they have stock")
    void fefoSkipsBlockedBatches() {
        // Both unusable batches must genuinely carry stock, and must expire sooner than farBatch,
        // or FEFO would pass them over for having nothing to give rather than for their status —
        // and the test would stay green with the status filter deleted outright.
        UUID expiredBatch = jdbc.queryForObject("""
                INSERT INTO inventory.batch (product_id, batch_no, expires_on, status)
                VALUES (?, ?, ?, 'EXPIRED') RETURNING id
                """, UUID.class, trackedProduct, unique("EXP"), LocalDate.now().plusDays(3));
        // Receive before flipping status: a receipt into a non-ACTIVE batch is a different rule.
        receive(trackedProduct, blockedBatch, "100");
        receive(trackedProduct, expiredBatch, "100");
        receive(trackedProduct, farBatch, "100");
        assertThat(availability.onHand(stockLocation, trackedProduct, blockedBatch))
                .as("the blocked batch really does hold stock").isEqualByComparingTo("100");
        assertThat(availability.onHand(stockLocation, trackedProduct, expiredBatch))
                .as("the expired batch really does hold stock").isEqualByComparingTo("100");

        List<StockReservationView> held = reservationService.reserve(
                reserveCommand(trackedProduct, null, "50", UUID.randomUUID(), UUID.randomUUID()));

        assertThat(held).hasSize(1);
        assertThat(held.get(0).batchId()).isEqualTo(farBatch);
    }

    @Test
    @DisplayName("a product where no candidate batch has an expiry falls back to manufactured_on ASC")
    void fefoFallsBackToManufacturedOnWhenNoExpiry() {
        UUID rawMilk = jdbc.queryForObject("""
                INSERT INTO catalog.product
                    (organization_id, code, name, base_uom_id, is_batch_tracked, shelf_life_days)
                VALUES (?, ?, 'Raw Milk', (SELECT base_uom_id FROM catalog.product WHERE id = ?), true, 1)
                RETURNING id
                """, UUID.class, organization, unique("RAW"), untrackedProduct);
        UUID olderBatch = jdbc.queryForObject("""
                INSERT INTO inventory.batch (product_id, batch_no, manufactured_on)
                VALUES (?, ?, ?) RETURNING id
                """, UUID.class, rawMilk, unique("D1"), LocalDate.now().minusDays(2));
        UUID newerBatch = jdbc.queryForObject("""
                INSERT INTO inventory.batch (product_id, batch_no, manufactured_on)
                VALUES (?, ?, ?) RETURNING id
                """, UUID.class, rawMilk, unique("D2"), LocalDate.now().minusDays(1));
        receive(rawMilk, olderBatch, "50");
        receive(rawMilk, newerBatch, "50");

        List<StockReservationView> held = reservationService.reserve(
                reserveCommand(rawMilk, null, "30", UUID.randomUUID(), UUID.randomUUID()));

        assertThat(held).hasSize(1);
        assertThat(held.get(0).batchId()).isEqualTo(olderBatch);
    }

    @Test
    @DisplayName("reserving more than is available writes nothing and fails with rich details")
    void reserveInsufficientStockWritesNothing() {
        receive(untrackedProduct, null, "10");
        UUID sourceDocId = UUID.randomUUID();

        assertThatThrownBy(() -> reservationService.reserve(
                reserveCommand(untrackedProduct, null, "50", sourceDocId, UUID.randomUUID())))
                .isInstanceOf(DomainException.class)
                .satisfies(e -> {
                    DomainException de = (DomainException) e;
                    assertThat(de.errorCode().code()).isEqualTo("INVENTORY.INSUFFICIENT_STOCK");
                    assertThat(de.details()).containsKeys("onHand", "reserved", "available", "requested");
                });

        assertThat(reservationQuery.findBySourceDoc("SALES_ORDER", sourceDocId))
                .as("no reservation row from the refused call").isEmpty();
        assertThat(availability.onHand(stockLocation, untrackedProduct, null)).isEqualByComparingTo("10");
        assertThat(jdbc.queryForObject("""
                SELECT quantity_reserved FROM inventory.stock_balance
                WHERE location_id = ? AND product_id = ?
                  AND batch_id = '00000000-0000-0000-0000-000000000000'
                """, BigDecimal.class, stockLocation, untrackedProduct))
                .as("quantity_reserved untouched by the refused call").isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("reserve refuses an expiresAt that is not strictly in the future")
    void reserveRefusesPastExpiresAt() {
        receive(untrackedProduct, null, "10");
        ReserveStockCommand command = new ReserveStockCommand(stockLocation, untrackedProduct, null,
                BigDecimal.ONE, "SALES_ORDER", UUID.randomUUID(), UUID.randomUUID(), Instant.now().minusSeconds(1));

        assertThatThrownBy(() -> reservationService.reserve(command))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).errorCode().code())
                .isEqualTo("INVENTORY.RESERVATION_EXPIRES_AT_NOT_FUTURE");
    }

    @Test
    @DisplayName("reserving twice for the same order line while the first hold is still ACTIVE is refused")
    void reserveIsIdempotentPerOrderLine() {
        receive(untrackedProduct, null, "100");
        UUID sourceDocId = UUID.randomUUID();
        UUID lineId = UUID.randomUUID();
        reservationService.reserve(reserveCommand(untrackedProduct, null, "10", sourceDocId, lineId));

        assertThatThrownBy(() -> reservationService.reserve(
                reserveCommand(untrackedProduct, null, "10", sourceDocId, lineId)))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).errorCode().code())
                .isEqualTo("INVENTORY.RESERVATION_ALREADY_HELD");

        // The replayed call wrote nothing — still exactly one ACTIVE row, ten reserved, not twenty.
        assertThat(reservationQuery.findBySourceDoc("SALES_ORDER", sourceDocId)).hasSize(1);
        assertThat(availability.available(stockLocation, untrackedProduct, null)).isEqualByComparingTo("90");
    }

    // ---------------------------------------------------------------- consume

    @Test
    @DisplayName("consume (full) posts one ISSUE for the reservation's own batch/quantity and transitions to CONSUMED")
    void consumeFullPostsIssueAndTransitions() {
        receive(untrackedProduct, null, "100");
        UUID sourceDocId = UUID.randomUUID();
        List<StockReservationView> held = reservationService.reserve(
                reserveCommand(untrackedProduct, null, "40", sourceDocId, UUID.randomUUID()));
        UUID reservationId = held.get(0).id();

        StockMovementView movement = reservationService.consume(reservationId,
                new ConsumeReservationCommand(null, "DELIVERY", UUID.randomUUID(), Instant.now()));

        assertThat(movement.movementType()).isEqualTo(MovementType.ISSUE);
        assertThat(movement.quantity()).isEqualByComparingTo("-40");
        assertThat(reservationQuery.findBySourceDoc("SALES_ORDER", sourceDocId).get(0).status())
                .isEqualTo(ReservationStatus.CONSUMED);
        assertThat(availability.onHand(stockLocation, untrackedProduct, null)).isEqualByComparingTo("60");
        assertThat(availability.available(stockLocation, untrackedProduct, null)).isEqualByComparingTo("60");
    }

    @Test
    @DisplayName("consume (partial) leaves the reservation ACTIVE with the true remainder")
    void consumePartialLeavesRemainderActive() {
        receive(untrackedProduct, null, "100");
        List<StockReservationView> held = reservationService.reserve(
                reserveCommand(untrackedProduct, null, "40", UUID.randomUUID(), UUID.randomUUID()));
        UUID reservationId = held.get(0).id();

        reservationService.consume(reservationId,
                new ConsumeReservationCommand(new BigDecimal("15"), "DELIVERY", UUID.randomUUID(), Instant.now()));

        StockReservationView after = reservationQuery.findBySourceDoc(
                held.get(0).sourceDocType(), held.get(0).sourceDocId()).get(0);
        assertThat(after.status()).isEqualTo(ReservationStatus.ACTIVE);
        assertThat(after.quantityConsumed()).isEqualByComparingTo("15");
        assertThat(after.remaining()).isEqualByComparingTo("25");
        assertThat(availability.available(stockLocation, untrackedProduct, null)).isEqualByComparingTo("60");
    }

    @Test
    @DisplayName("consuming more than what's still held is refused, writing nothing")
    void consumeMoreThanHeldRefused() {
        receive(untrackedProduct, null, "100");
        List<StockReservationView> held = reservationService.reserve(
                reserveCommand(untrackedProduct, null, "40", UUID.randomUUID(), UUID.randomUUID()));

        assertThatThrownBy(() -> reservationService.consume(held.get(0).id(),
                new ConsumeReservationCommand(new BigDecimal("41"), "DELIVERY", UUID.randomUUID(), Instant.now())))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).errorCode().code())
                .isEqualTo("INVENTORY.RESERVATION_QUANTITY_EXCEEDS_HELD");

        assertThat(availability.onHand(stockLocation, untrackedProduct, null)).isEqualByComparingTo("100");
    }

    @Test
    @DisplayName("consuming an already-consumed reservation is refused, not a second movement")
    void consumeTwiceRefused() {
        receive(untrackedProduct, null, "100");
        List<StockReservationView> held = reservationService.reserve(
                reserveCommand(untrackedProduct, null, "40", UUID.randomUUID(), UUID.randomUUID()));
        reservationService.consume(held.get(0).id(),
                new ConsumeReservationCommand(null, "DELIVERY", UUID.randomUUID(), Instant.now()));

        assertThatThrownBy(() -> reservationService.consume(held.get(0).id(),
                new ConsumeReservationCommand(null, "DELIVERY", UUID.randomUUID(), Instant.now())))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).errorCode().code())
                .isEqualTo("INVENTORY.RESERVATION_NOT_ACTIVE");
    }

    @Test
    @DisplayName("consuming a reservation whose batch has since been blocked is refused")
    void consumeAgainstBlockedBatchRefused() {
        receive(trackedProduct, farBatch, "100");
        List<StockReservationView> held = reservationService.reserve(
                reserveCommand(trackedProduct, farBatch, "10", UUID.randomUUID(), UUID.randomUUID()));
        jdbc.update("UPDATE inventory.batch SET status = 'BLOCKED' WHERE id = ?", farBatch);

        assertThatThrownBy(() -> reservationService.consume(held.get(0).id(),
                new ConsumeReservationCommand(null, "DELIVERY", UUID.randomUUID(), Instant.now())))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).errorCode().code())
                .isEqualTo("INVENTORY.BATCH_NOT_ACTIVE");
    }

    @Test
    @DisplayName("consuming a reservation whose stock location has since been archived is refused, same as a fresh issue would be")
    void consumeAgainstArchivedStockLocationRefused() {
        receive(untrackedProduct, null, "100");
        List<StockReservationView> held = reservationService.reserve(
                reserveCommand(untrackedProduct, null, "10", UUID.randomUUID(), UUID.randomUUID()));
        jdbc.update("UPDATE organization.location SET status = 'ARCHIVED' WHERE id = ?", stockLocation);

        assertThatThrownBy(() -> reservationService.consume(held.get(0).id(),
                new ConsumeReservationCommand(null, "DELIVERY", UUID.randomUUID(), Instant.now())))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).errorCode().code())
                .isEqualTo("INVENTORY.LOCATION_INACTIVE");
    }

    // ---------------------------------------------------------------- release

    @Test
    @DisplayName("release on ACTIVE returns stock to available immediately")
    void releaseReturnsStock() {
        receive(untrackedProduct, null, "100");
        List<StockReservationView> held = reservationService.reserve(
                reserveCommand(untrackedProduct, null, "40", UUID.randomUUID(), UUID.randomUUID()));

        reservationService.release(held.get(0).id());

        assertThat(availability.available(stockLocation, untrackedProduct, null)).isEqualByComparingTo("100");
        assertThat(reservationQuery.findBySourceDoc(
                held.get(0).sourceDocType(), held.get(0).sourceDocId()).get(0).status())
                .isEqualTo(ReservationStatus.RELEASED);
    }

    @Test
    @DisplayName("release is a no-op on an already-released reservation")
    void releaseTwiceIsNoOp() {
        receive(untrackedProduct, null, "100");
        List<StockReservationView> held = reservationService.reserve(
                reserveCommand(untrackedProduct, null, "40", UUID.randomUUID(), UUID.randomUUID()));
        reservationService.release(held.get(0).id());

        reservationService.release(held.get(0).id());

        assertThat(availability.available(stockLocation, untrackedProduct, null)).isEqualByComparingTo("100");
    }

    @Test
    @DisplayName("release on a CONSUMED reservation is refused — the goods are already gone")
    void releaseOnConsumedRefused() {
        receive(untrackedProduct, null, "100");
        List<StockReservationView> held = reservationService.reserve(
                reserveCommand(untrackedProduct, null, "40", UUID.randomUUID(), UUID.randomUUID()));
        reservationService.consume(held.get(0).id(),
                new ConsumeReservationCommand(null, "DELIVERY", UUID.randomUUID(), Instant.now()));

        assertThatThrownBy(() -> reservationService.release(held.get(0).id()))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).errorCode().code())
                .isEqualTo("INVENTORY.RESERVATION_NOT_ACTIVE");
    }

    // ---------------------------------------------------------------- reconciliation (test 2's spirit)

    @Test
    @DisplayName("sum of ACTIVE reservations for a balance row equals its quantity_reserved")
    void reconciliationHoldsAfterAMixedSequence() {
        receive(untrackedProduct, null, "200");
        List<StockReservationView> first = reservationService.reserve(
                reserveCommand(untrackedProduct, null, "50", UUID.randomUUID(), UUID.randomUUID()));
        List<StockReservationView> second = reservationService.reserve(
                reserveCommand(untrackedProduct, null, "30", UUID.randomUUID(), UUID.randomUUID()));
        reservationService.consume(first.get(0).id(),
                new ConsumeReservationCommand(new BigDecimal("20"), "DELIVERY", UUID.randomUUID(), Instant.now()));
        reservationService.release(second.get(0).id());
        // Plan 17: a loss that leaves on-hand (20) below what is still held (30), then a partial
        // consume of that hold — both reconciliations must survive on-hand < reserved.
        inventoryService.adjust(UUID.randomUUID().toString(), new AdjustStockCommand(stockLocation, untrackedProduct, null,
                new BigDecimal("-160"), BigDecimal.ZERO,
                AdjustmentReason.WASTAGE, null, null));
        reservationService.consume(first.get(0).id(),
                new ConsumeReservationCommand(new BigDecimal("10"), "DELIVERY", UUID.randomUUID(), Instant.now()));

        BigDecimal sumActive = reservationQuery.findBySourceDoc(
                        first.get(0).sourceDocType(), first.get(0).sourceDocId()).stream()
                .filter(r -> r.status() == ReservationStatus.ACTIVE)
                .map(StockReservationView::remaining)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal quantityReserved = jdbc.queryForObject("""
                SELECT quantity_reserved FROM inventory.stock_balance
                WHERE location_id = ? AND product_id = ? AND batch_id = '00000000-0000-0000-0000-000000000000'
                """, BigDecimal.class, stockLocation, untrackedProduct);
        BigDecimal quantityOnHand = jdbc.queryForObject("""
                SELECT quantity_on_hand FROM inventory.stock_balance
                WHERE location_id = ? AND product_id = ? AND batch_id = '00000000-0000-0000-0000-000000000000'
                """, BigDecimal.class, stockLocation, untrackedProduct);
        BigDecimal ledgerSum = jdbc.queryForObject("""
                SELECT COALESCE(SUM(quantity), 0) FROM inventory.stock_movement
                WHERE location_id = ? AND product_id = ?
                """, BigDecimal.class, stockLocation, untrackedProduct);

        assertThat(quantityReserved).isEqualByComparingTo("20");
        assertThat(quantityOnHand).as("on hand now below reserved").isEqualByComparingTo("10");
        assertThat(sumActive).isEqualByComparingTo(quantityReserved);
        assertThat(ledgerSum).as("Test 2: ledger replay equals the balance").isEqualByComparingTo(quantityOnHand);
    }

    // ---------------------------------------------------------------- StockAvailabilityQuery

    @Test
    @DisplayName("availableAcrossBatches sums every ACTIVE batch of a tracked product")
    void availableAcrossBatchesSumsTrackedProduct() {
        receive(trackedProduct, nearBatch, "60");
        receive(trackedProduct, farBatch, "400");
        receive(trackedProduct, blockedBatch, "1000");
        reservationService.reserve(reserveCommand(trackedProduct, nearBatch, "10", UUID.randomUUID(), UUID.randomUUID()));

        assertThat(availability.availableAcrossBatches(stockLocation, trackedProduct))
                .isEqualByComparingTo("450");
    }

    @Test
    @DisplayName("availableAcrossBatches for an untracked product is not zero — the nil-sentinel row counts")
    void availableAcrossBatchesForUntrackedProduct() {
        receive(untrackedProduct, null, "247.5");

        assertThat(availability.availableAcrossBatches(stockLocation, untrackedProduct))
                .isEqualByComparingTo("247.5");
    }

    // ---------------------------------------------------------------- ReservationQuery

    @Test
    @DisplayName("findActiveByBatch surfaces holds against a batch, for recall support")
    void findActiveByBatchSurfacesHolds() {
        receive(trackedProduct, farBatch, "100");
        reservationService.reserve(reserveCommand(trackedProduct, farBatch, "10", UUID.randomUUID(), UUID.randomUUID()));

        assertThat(reservationQuery.findActiveByBatch(farBatch)).hasSize(1);
        assertThat(reservationQuery.findActiveByBatch(nearBatch)).isEmpty();
    }

    @Test
    @DisplayName("findBySourceDoc reads rows seeded with raw SQL, not built by the code under test")
    void findBySourceDocReadsRawSeededRows() {
        UUID sourceDocId = UUID.randomUUID();
        UUID lineA = UUID.randomUUID();
        UUID lineB = UUID.randomUUID();
        UUID rowA = jdbc.queryForObject("""
                INSERT INTO inventory.stock_reservation
                    (location_id, product_id, quantity, source_doc_type, source_doc_id,
                     source_doc_line_id, expires_at)
                VALUES (?, ?, 12, 'SALES_ORDER', ?, ?, now() + interval '1 day') RETURNING id
                """, UUID.class, stockLocation, untrackedProduct, sourceDocId, lineA);
        UUID rowB = jdbc.queryForObject("""
                INSERT INTO inventory.stock_reservation
                    (location_id, product_id, quantity, source_doc_type, source_doc_id,
                     source_doc_line_id, expires_at, status)
                VALUES (?, ?, 8, 'SALES_ORDER', ?, ?, now() + interval '1 day', 'RELEASED') RETURNING id
                """, UUID.class, stockLocation, untrackedProduct, sourceDocId, lineB);

        List<StockReservationView> found = reservationQuery.findBySourceDoc("SALES_ORDER", sourceDocId);

        assertThat(found).extracting(StockReservationView::id).containsExactlyInAnyOrder(rowA, rowB);
        assertThat(found).extracting(StockReservationView::sourceDocLineId)
                .containsExactlyInAnyOrder(lineA, lineB);
        // Unrelated document — proves the query filters, not just returns everything.
        assertThat(reservationQuery.findBySourceDoc("SALES_ORDER", UUID.randomUUID())).isEmpty();
    }

    @Test
    @DisplayName("existsActiveForSourceDoc reads a row seeded with raw SQL, not built by the code under test")
    void existsActiveForSourceDocReadsRawSeededRow() {
        UUID sourceDocId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO inventory.stock_reservation
                    (location_id, product_id, quantity, source_doc_type, source_doc_id,
                     source_doc_line_id, expires_at, status)
                VALUES (?, ?, 5, 'SALES_ORDER', ?, ?, now() + interval '1 day', 'EXPIRED')
                """, stockLocation, untrackedProduct, sourceDocId, UUID.randomUUID());

        // An EXPIRED-only row for this document: not ACTIVE, so this must read false.
        assertThat(reservationQuery.existsActiveForSourceDoc("SALES_ORDER", sourceDocId)).isFalse();

        jdbc.update("""
                INSERT INTO inventory.stock_reservation
                    (location_id, product_id, quantity, source_doc_type, source_doc_id,
                     source_doc_line_id, expires_at)
                VALUES (?, ?, 5, 'SALES_ORDER', ?, ?, now() + interval '1 day')
                """, stockLocation, untrackedProduct, sourceDocId, UUID.randomUUID());

        assertThat(reservationQuery.existsActiveForSourceDoc("SALES_ORDER", sourceDocId)).isTrue();
    }

    @Test
    @DisplayName("blocking a batch with an open reservation writes an audit entry naming the stranded hold")
    void blockingBatchWithOpenReservationAudits() {
        receive(trackedProduct, farBatch, "100");
        reservationService.reserve(reserveCommand(trackedProduct, farBatch, "10", UUID.randomUUID(), UUID.randomUUID()));
        int before = jdbc.queryForObject("""
                SELECT count(*) FROM platform.audit_log
                WHERE action = 'INVENTORY.BATCH_BLOCKED_WITH_OPEN_RESERVATIONS' AND entity_id = ?
                """, Integer.class, farBatch);

        batchService.block(farBatch);

        int after = jdbc.queryForObject("""
                SELECT count(*) FROM platform.audit_log
                WHERE action = 'INVENTORY.BATCH_BLOCKED_WITH_OPEN_RESERVATIONS' AND entity_id = ?
                """, Integer.class, farBatch);
        assertThat(after).isEqualTo(before + 1);
        // The reservation is left ACTIVE, not silently released — a human must re-allocate.
        assertThat(reservationQuery.findActiveByBatch(farBatch)).hasSize(1);
    }

    @Test
    @DisplayName("existsActiveForSourceDoc is true only while a hold is ACTIVE")
    void existsActiveForSourceDoc() {
        receive(untrackedProduct, null, "100");
        UUID sourceDocId = UUID.randomUUID();
        List<StockReservationView> held = reservationService.reserve(
                reserveCommand(untrackedProduct, null, "10", sourceDocId, UUID.randomUUID()));

        assertThat(reservationQuery.existsActiveForSourceDoc("SALES_ORDER", sourceDocId)).isTrue();
        reservationService.release(held.get(0).id());
        assertThat(reservationQuery.existsActiveForSourceDoc("SALES_ORDER", sourceDocId)).isFalse();
    }

    // ---------------------------------------------------------------- unreserved issue vs a hold

    @Test
    @DisplayName("an unreserved ledger ISSUE against a balance with more reserved than it would leave on hand is refused")
    void unreservedIssueCannotEatReservedStock() {
        receive(untrackedProduct, null, "20");
        reservationService.reserve(reserveCommand(untrackedProduct, null, "15", UUID.randomUUID(), UUID.randomUUID()));

        assertThatThrownBy(() -> ledger.post(new PostMovementCommand(stockLocation, untrackedProduct, null,
                new BigDecimal("-10"), BigDecimal.ZERO, MovementType.ISSUE,
                "WALK_IN", UUID.randomUUID(), Instant.now())))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).errorCode().code())
                .isEqualTo("INVENTORY.INSUFFICIENT_STOCK");

        assertThat(availability.onHand(stockLocation, untrackedProduct, null)).isEqualByComparingTo("20");
    }

    @Test
    @DisplayName("an unreserved ledger ISSUE that leaves enough for what's reserved is allowed")
    void unreservedIssueThatDoesNotTouchReservedStockIsAllowed() {
        receive(untrackedProduct, null, "20");
        reservationService.reserve(reserveCommand(untrackedProduct, null, "15", UUID.randomUUID(), UUID.randomUUID()));

        ledger.post(new PostMovementCommand(stockLocation, untrackedProduct, null,
                new BigDecimal("-5"), BigDecimal.ZERO, MovementType.ISSUE,
                "WALK_IN", UUID.randomUUID(), Instant.now()));

        assertThat(availability.onHand(stockLocation, untrackedProduct, null)).isEqualByComparingTo("15");
    }

    // ---------------------------------------------------------------- listForLocation (HTTP-backing) pagination

    @Test
    @DisplayName("listForLocation pages past the first page via the created_at/id keyset cursor")
    void listForLocationPaginates() {
        receive(untrackedProduct, null, "1000");
        for (int i = 0; i < 5; i++) {
            reservationService.reserve(
                    reserveCommand(untrackedProduct, null, "10", UUID.randomUUID(), UUID.randomUUID()));
        }

        CursorPage<StockReservationListView> firstPage = reservationServiceImpl.listForLocation(
                stockLocation, untrackedProduct, ReservationStatus.ACTIVE, null, 3);
        assertThat(firstPage.items()).hasSize(3);
        assertThat(firstPage.nextCursor()).isNotNull();

        CursorPage<StockReservationListView> secondPage = reservationServiceImpl.listForLocation(
                stockLocation, untrackedProduct, ReservationStatus.ACTIVE, firstPage.nextCursor(), 3);
        assertThat(secondPage.items()).hasSize(2);
        assertThat(secondPage.nextCursor()).isNull();

        // No overlap between the two pages.
        List<UUID> firstIds = firstPage.items().stream().map(StockReservationListView::id).toList();
        List<UUID> secondIds = secondPage.items().stream().map(StockReservationListView::id).toList();
        assertThat(firstIds).doesNotContainAnyElementsOf(secondIds);

        // Every row names its place (core plan 29): the id the caller asked for, with the current code and name.
        assertThat(firstPage.items()).allSatisfy(row -> {
            assertThat(row.location().id()).isEqualTo(stockLocation);
            assertThat(row.location().name()).isEqualTo("Main Store");
            assertThat(row.location().code().value())
                    .isEqualTo(jdbc.queryForObject("SELECT code FROM organization.location WHERE id = ?", String.class, stockLocation));
        });
    }

    // ---------------------------------------------------------------- lockCandidateBalances

    @Test
    @DisplayName("lockCandidateBalances outside a transaction fails loudly instead of silently "
            + "locking and releasing everything before returning — module-auditor/definition-of-"
            + "done-auditor, sixth pass: MANDATORY propagation, not the class default, since this "
            + "method's whole point is locks that outlive the call")
    void lockCandidateBalancesRequiresAnAlreadyOpenTransaction() {
        assertThatThrownBy(() -> reservationServiceImpl.lockCandidateBalances(stockLocation, trackedProduct))
                .isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);
    }

    private int lockWaiters() {
        return jdbc.queryForObject("""
                select count(*) from pg_stat_activity
                where wait_event_type = 'Lock' and datname = current_database()
                  and cardinality(pg_blocking_pids(pid)) > 0
                """, Integer.class);
    }

    /** Deterministic, not timing-based: waits until Postgres itself reports {@code n} sessions
     *  genuinely blocked on a lock, rather than racing two threads and hoping they overlap. */
    private void awaitWaiters(int n) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5000;
        while (lockWaiters() < n) {
            if (System.currentTimeMillis() > deadline) {
                throw new AssertionError("never saw " + n + " lock waiters");
            }
            Thread.sleep(20);
        }
    }

    @Test
    @DisplayName("lockCandidateBalances locks every existing batch, including a BLOCKED one — a "
            + "superset of what reserve() itself would ever draw from, which is what makes calling "
            + "it first safe for a later reserve() on the same product")
    void lockCandidateBalancesLocksABlockedBatchToo() throws Exception {
        receive(trackedProduct, nearBatch, "100");
        receive(trackedProduct, farBatch, "100");
        receive(trackedProduct, blockedBatch, "100");

        ExecutorService pool = Executors.newFixedThreadPool(2);
        TransactionTemplate tx = new TransactionTemplate(txManager);
        try (Connection second = dataSource.getConnection()) {
            second.setAutoCommit(false);
            java.util.concurrent.CountDownLatch locked = new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
            Future<?> holder = pool.submit(() -> tx.executeWithoutResult(_ -> {
                reservationServiceImpl.lockCandidateBalances(stockLocation, trackedProduct);
                locked.countDown();
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));
            // Must wait for holder to have ALL its locks before starting the second connection's
            // attempt — submitting both at once races who reaches the row first, and if the second
            // connection won that race instead, holder would block waiting for a lock this method's
            // own release path (below) can never reach in time to free — a deadlock in the test
            // itself, not a product bug (caught exactly this way once, while writing this test).
            assertThat(locked.await(5, TimeUnit.SECONDS)).as("holder never finished locking").isTrue();

            // A second connection locking the BLOCKED batch's own row must genuinely wait — reserve()
            // itself would never touch this batch, so if lockCandidateBalances only locked what
            // reserve() draws from, this row would be free the moment holder took its own locks.
            Future<?> waiter = pool.submit(() -> {
                try (PreparedStatement ps = second.prepareStatement(
                        "select 1 from inventory.stock_balance where location_id = ? and product_id = ? "
                                + "and batch_id = ? for update")) {
                    ps.setObject(1, stockLocation);
                    ps.setObject(2, trackedProduct);
                    ps.setObject(3, blockedBatch);
                    ps.executeQuery();
                    return null;
                }
            });
            awaitWaiters(1);
            release.countDown();

            holder.get(10, TimeUnit.SECONDS);
            waiter.get(10, TimeUnit.SECONDS);
            second.rollback();
        } finally {
            pool.shutdownNow();
        }
    }

    // ---------------------------------------------------------------- plan 17: loss below reserved

    @Test
    @DisplayName("plan 17: a WASTAGE adjustment may drop on-hand below an active hold; the hold stays, "
            + "and consuming it in full then refuses to go below zero in a deny-negative stock location "
            + "while consuming what is actually left succeeds")
    void lossBelowReservedIsRecordedAndTheHoldFindsOutAtConsume() {
        receive(untrackedProduct, null, "10");
        List<StockReservationView> held = reservationService.reserve(
                reserveCommand(untrackedProduct, null, "10", UUID.randomUUID(), UUID.randomUUID()));
        UUID reservationId = held.get(0).id();

        inventoryService.adjust(UUID.randomUUID().toString(), new AdjustStockCommand(stockLocation, untrackedProduct, null,
                new BigDecimal("-3"), BigDecimal.ZERO,
                AdjustmentReason.WASTAGE, null, null));

        assertThat(jdbc.queryForObject("""
                select quantity_on_hand from inventory.stock_balance
                where location_id = ? and product_id = ?""", BigDecimal.class, stockLocation, untrackedProduct))
                .isEqualByComparingTo("7");
        assertThat(jdbc.queryForObject("""
                select quantity_reserved from inventory.stock_balance
                where location_id = ? and product_id = ?""", BigDecimal.class, stockLocation, untrackedProduct))
                .isEqualByComparingTo("10");
        assertThat(jdbc.queryForObject("select status from inventory.stock_reservation where id = ?",
                String.class, reservationId)).isEqualTo("ACTIVE");

        assertThatThrownBy(() -> reservationService.consume(reservationId, new ConsumeReservationCommand(
                new BigDecimal("10"), "DELIVERY", UUID.randomUUID(), Instant.now())))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).errorCode().code())
                .isEqualTo("INVENTORY.INSUFFICIENT_STOCK");

        reservationService.consume(reservationId, new ConsumeReservationCommand(
                new BigDecimal("7"), "DELIVERY", UUID.randomUUID(), Instant.now()));
        assertThat(availability.onHand(stockLocation, untrackedProduct, null)).isEqualByComparingTo("0");
    }

    private void writeOff(UUID productId, UUID batchId, String quantity, AdjustmentReason reason) {
        inventoryService.adjust(UUID.randomUUID().toString(), new AdjustStockCommand(stockLocation,
                productId, batchId, new BigDecimal(quantity), BigDecimal.ZERO, reason, null, null));
    }

    private BigDecimal onHandRow(UUID productId, UUID batchId) {
        return jdbc.queryForObject("""
                select quantity_on_hand from inventory.stock_balance
                where location_id = ? and product_id = ? and batch_id = ?""",
                BigDecimal.class, stockLocation, productId,
                batchId == null ? UUID.fromString("00000000-0000-0000-0000-000000000000") : batchId);
    }

    @Test
    @DisplayName("plan 17 fix round: a batch holding more than it has on hand counts as zero in the "
            + "aggregate availability, not negative — the pre-check agrees with what reserve() covers")
    void aggregateAvailabilityClampsABatchBelowItsHold() {
        // Raw SQL: near has 5 on hand against 10 held (a loss after the hold), far has 10 free.
        jdbc.update("""
                INSERT INTO inventory.stock_balance
                    (location_id, product_id, batch_id, quantity_on_hand, quantity_reserved)
                VALUES (?, ?, ?, 5, 10), (?, ?, ?, 10, 0)
                """, stockLocation, trackedProduct, nearBatch, stockLocation, trackedProduct, farBatch);

        assertThat(availability.availableAcrossBatches(stockLocation, trackedProduct))
                .isEqualByComparingTo("10");
        assertThat(availability.availableAcrossBatchesNotExpiringBefore(stockLocation, trackedProduct,
                Instant.now())).isEqualByComparingTo("10");
        assertThat(availability.available(stockLocation, trackedProduct, nearBatch))
                .as("a single row still reports honestly").isEqualByComparingTo("-5");

        List<StockReservationView> held = reservationService.reserve(
                reserveCommand(trackedProduct, null, "10", UUID.randomUUID(), UUID.randomUUID()));
        assertThat(held).hasSize(1);
        assertThat(held.get(0).batchId()).isEqualTo(farBatch);
    }

    @Test
    @DisplayName("plan 17: in an allow-negative stock location, consuming a full hold after a loss goes "
            + "through and takes on-hand below zero")
    void consumeAfterALossGoesNegativeWhereAllowed() {
        jdbc.update("INSERT INTO inventory.location_setting (location_id, allow_negative_stock) VALUES (?, true) ON CONFLICT (location_id) DO UPDATE SET allow_negative_stock = true", stockLocation);
        receive(untrackedProduct, null, "10");
        UUID reservationId = reservationService.reserve(
                reserveCommand(untrackedProduct, null, "10", UUID.randomUUID(), UUID.randomUUID()))
                .get(0).id();
        writeOff(untrackedProduct, null, "-3", AdjustmentReason.DAMAGE);

        reservationService.consume(reservationId, new ConsumeReservationCommand(
                new BigDecimal("10"), "DELIVERY", UUID.randomUUID(), Instant.now()));

        assertThat(onHandRow(untrackedProduct, null)).isEqualByComparingTo("-3");
        assertThat(jdbc.queryForObject("""
                select quantity_reserved from inventory.stock_balance
                where location_id = ? and product_id = ?""", BigDecimal.class, stockLocation, untrackedProduct))
                .isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("plan 17 fix round: stock in an EXPIRED or BLOCKED batch can be written off — "
            + "selling or transferring from it stays refused")
    void expiredAndBlockedBatchesCanBeWrittenOff() {
        UUID expiredBatch = jdbc.queryForObject("""
                INSERT INTO inventory.batch (product_id, batch_no, expires_on, status)
                VALUES (?, ?, ?, 'EXPIRED') RETURNING id
                """, UUID.class, trackedProduct, unique("EXP"), LocalDate.now().minusDays(1));
        jdbc.update("""
                INSERT INTO inventory.stock_balance
                    (location_id, product_id, batch_id, quantity_on_hand, quantity_reserved)
                VALUES (?, ?, ?, 6, 0), (?, ?, ?, 4, 0)
                """, stockLocation, trackedProduct, expiredBatch, stockLocation, trackedProduct, blockedBatch);

        writeOff(trackedProduct, expiredBatch, "-6", AdjustmentReason.EXPIRY);
        writeOff(trackedProduct, blockedBatch, "-4", AdjustmentReason.WASTAGE);

        assertThat(onHandRow(trackedProduct, expiredBatch)).isEqualByComparingTo("0");
        assertThat(onHandRow(trackedProduct, blockedBatch)).isEqualByComparingTo("0");
        assertThatThrownBy(() -> ledger.post(new PostMovementCommand(stockLocation, trackedProduct,
                expiredBatch, new BigDecimal("-1"), BigDecimal.ONE, MovementType.ISSUE, "GRN",
                UUID.randomUUID(), Instant.now())))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).errorCode().code())
                .isEqualTo("INVENTORY.BATCH_NOT_ACTIVE");
    }

    @Test
    @DisplayName("plan 17 fix round: reversing a mistaken receipt may take on-hand below what is "
            + "held; an ordinary ledger ISSUE of the same quantity is still refused")
    void receiptReversalMayGoBelowReserved() {
        // Raw SQL: 12 on hand against 10 held — a loss of 3 then a mistaken receipt of 5.
        jdbc.update("""
                INSERT INTO inventory.stock_balance
                    (location_id, product_id, quantity_on_hand, quantity_reserved)
                VALUES (?, ?, 12, 10)
                """, stockLocation, untrackedProduct);
        PostMovementCommand undoFive = new PostMovementCommand(stockLocation, untrackedProduct, null,
                new BigDecimal("-5"), BigDecimal.ONE, MovementType.ISSUE, "GRN", UUID.randomUUID(),
                Instant.now());

        assertThatThrownBy(() -> ledger.post(undoFive))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).errorCode().code())
                .isEqualTo("INVENTORY.INSUFFICIENT_STOCK");

        ledger.reverseReceipt(undoFive);
        assertThat(onHandRow(untrackedProduct, null)).isEqualByComparingTo("7");
    }

    @Test
    @DisplayName("plan 17 fix round: a receipt reversal from an EXPIRED batch goes through — an "
            + "ordinary ledger ISSUE from the same batch is still refused")
    void receiptReversalFromAnExpiredBatch() {
        UUID expiredBatch = jdbc.queryForObject("""
                INSERT INTO inventory.batch (product_id, batch_no, expires_on, status)
                VALUES (?, ?, ?, 'EXPIRED') RETURNING id
                """, UUID.class, trackedProduct, unique("EXPR"), LocalDate.now().minusDays(1));
        jdbc.update("""
                INSERT INTO inventory.stock_balance
                    (location_id, product_id, batch_id, quantity_on_hand, quantity_reserved)
                VALUES (?, ?, ?, 8, 0)
                """, stockLocation, trackedProduct, expiredBatch);
        PostMovementCommand undoFive = new PostMovementCommand(stockLocation, trackedProduct,
                expiredBatch, new BigDecimal("-5"), BigDecimal.ONE, MovementType.ISSUE, "GRN",
                UUID.randomUUID(), Instant.now());

        assertThatThrownBy(() -> ledger.post(undoFive))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).errorCode().code())
                .isEqualTo("INVENTORY.BATCH_NOT_ACTIVE");

        ledger.reverseReceipt(undoFive);
        assertThat(onHandRow(trackedProduct, expiredBatch)).isEqualByComparingTo("3");
    }
}
