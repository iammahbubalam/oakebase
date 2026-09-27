package com.oakebase.inventory;

import com.oakebase.inventory.api.command.BatchCommand;
import com.oakebase.inventory.api.command.PostMovementCommand;
import com.oakebase.inventory.api.command.StockLedger;
import com.oakebase.inventory.api.query.BatchQuery;
import com.oakebase.inventory.api.query.StockAvailabilityQuery;
import com.oakebase.inventory.api.type.MovementType;
import com.oakebase.inventory.api.view.BatchView;
import com.oakebase.inventory.api.view.StockMovementView;
import com.oakebase.platform.api.error.DomainException;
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

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The contract {@code purchasing}/{@code sales} will actually call — through
 * {@code inventory.api}, never through the service. Data is seeded with raw SQL rather than
 * through the services, so a bug in a service cannot make a query test pass by agreeing with it —
 * same discipline as {@code organization.PublishedApiIT}.
 */
@DisplayName("inventory published API")
class InventoryPublishedApiIT extends AbstractIntegrationTest {

    @Autowired
    private StockLedger ledger;

    @Autowired
    private StockAvailabilityQuery availability;

    @Autowired
    private BatchQuery batchQuery;

    @Autowired
    private BatchCommand batchCommand;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private List<PrincipalResolver> resolvers;

    private UUID organization;
    private UUID warehouse;
    private UUID untrackedProduct;
    private UUID trackedProduct;
    private UUID batch;
    private UUID blockedBatch;

    private static String unique(String prefix) {
        return UniqueCode.of(prefix);
    }

    @BeforeEach
    void seed() {
        organization = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Ledger Co')
                RETURNING id
                """, UUID.class, unique("LO"));

        warehouse = jdbc.queryForObject("""
                INSERT INTO organization.warehouse (organization_id, code, name)
                VALUES (?, ?, 'Main Store') RETURNING id
                """, UUID.class, organization, unique("WH"));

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

        batch = jdbc.queryForObject("""
                INSERT INTO inventory.batch (product_id, batch_no) VALUES (?, ?) RETURNING id
                """, UUID.class, trackedProduct, unique("B"));

        blockedBatch = jdbc.queryForObject("""
                INSERT INTO inventory.batch (product_id, batch_no, status) VALUES (?, ?, 'BLOCKED')
                RETURNING id
                """, UUID.class, trackedProduct, unique("BB"));

        // StockLedger.post skips authorization, but every real caller (purchasing, sales) invokes
        // it inside an authenticated request, and the movement records who posted it. Mirror that.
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

    // ---------------------------------------------------------------- StockLedger

    @Test
    @DisplayName("post accepts a RECEIPT and computes total cost")
    void postReceipt() {
        StockMovementView view = ledger.post(new PostMovementCommand(
                warehouse, untrackedProduct, null, new BigDecimal("100"), new BigDecimal("5.00"),
                MovementType.RECEIPT, "GRN", UUID.randomUUID(), Instant.now()));

        assertThat(view.movementType()).isEqualTo(MovementType.RECEIPT);
        assertThat(view.totalCost()).isEqualByComparingTo("500.0000");
        assertThat(availability.onHand(warehouse, untrackedProduct, null)).isEqualByComparingTo("100");
    }

    @Test
    @DisplayName("post accepts an ISSUE and values it at the current average, ignoring the caller's unit cost")
    void postIssueValuedAtAverage() {
        ledger.post(new PostMovementCommand(warehouse, untrackedProduct, null,
                new BigDecimal("100"), new BigDecimal("5.00"), MovementType.RECEIPT,
                "GRN", UUID.randomUUID(), Instant.now()));

        StockMovementView issued = ledger.post(new PostMovementCommand(warehouse, untrackedProduct,
                null, new BigDecimal("-40"), new BigDecimal("999"), MovementType.ISSUE,
                "DELIVERY", UUID.randomUUID(), Instant.now()));

        assertThat(issued.unitCost()).isEqualByComparingTo("5.0000");
        assertThat(availability.onHand(warehouse, untrackedProduct, null)).isEqualByComparingTo("60");
    }

    @Test
    @DisplayName("post rejects anything other than RECEIPT or ISSUE")
    void postRejectsNonReceivingOrIssuingTypes() {
        assertThatThrownBy(() -> ledger.post(new PostMovementCommand(warehouse, untrackedProduct,
                null, new BigDecimal("1"), BigDecimal.TEN, MovementType.ADJUSTMENT_IN,
                "X", UUID.randomUUID(), Instant.now())))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).errorCode().code())
                .isEqualTo("INVENTORY.MOVEMENT_INVALID_TYPE_FOR_ENDPOINT");
    }

    @Test
    @DisplayName("the command's own compact constructor rejects a null quantity — not a deep NPE")
    void commandRejectsNullQuantity() {
        assertThatThrownBy(() -> new PostMovementCommand(warehouse, untrackedProduct, null,
                null, BigDecimal.TEN, MovementType.RECEIPT, "GRN", UUID.randomUUID(), Instant.now()))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("quantity");
    }

    @Test
    @DisplayName("post on a batch-tracked product without a batch is refused")
    void postRequiresBatchWhenTracked() {
        assertThatThrownBy(() -> ledger.post(new PostMovementCommand(warehouse, trackedProduct,
                null, new BigDecimal("1"), BigDecimal.TEN, MovementType.RECEIPT,
                "GRN", UUID.randomUUID(), Instant.now())))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).errorCode().code())
                .isEqualTo("INVENTORY.BATCH_REQUIRED");
    }

    @Test
    @DisplayName("post an ISSUE against a blocked batch is refused")
    void postIssueAgainstBlockedBatchRefused() {
        ledger.post(new PostMovementCommand(warehouse, trackedProduct, batch,
                new BigDecimal("10"), BigDecimal.TEN, MovementType.RECEIPT,
                "GRN", UUID.randomUUID(), Instant.now()));

        assertThatThrownBy(() -> ledger.post(new PostMovementCommand(warehouse, trackedProduct,
                blockedBatch, new BigDecimal("-1"), BigDecimal.ZERO, MovementType.ISSUE,
                "DELIVERY", UUID.randomUUID(), Instant.now())))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).errorCode().code())
                .isEqualTo("INVENTORY.BATCH_NOT_ACTIVE");
    }

    // ---------------------------------------------------------------- StockAvailabilityQuery

    @Test
    @DisplayName("onHand is zero for a triple with no balance row, never an error")
    void onHandZeroWhenNoRow() {
        assertThat(availability.onHand(warehouse, untrackedProduct, null)).isEqualByComparingTo("0");
        assertThat(availability.available(UUID.randomUUID(), UUID.randomUUID(), null))
                .isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("onHand reads a positive balance seeded with raw SQL — not built by the code under test")
    void onHandReadsARawSeededBalance() {
        jdbc.update("""
                INSERT INTO inventory.stock_balance (warehouse_id, product_id, quantity_on_hand)
                VALUES (?, ?, 42.5)
                """, warehouse, untrackedProduct);
        jdbc.update("""
                INSERT INTO inventory.stock_balance (warehouse_id, product_id, batch_id, quantity_on_hand)
                VALUES (?, ?, ?, 7)
                """, warehouse, trackedProduct, batch);

        assertThat(availability.onHand(warehouse, untrackedProduct, null)).isEqualByComparingTo("42.5");
        assertThat(availability.onHand(warehouse, trackedProduct, batch)).isEqualByComparingTo("7");
        // batchId == null on a tracked product addresses only the nil-batch row, which has none.
        assertThat(availability.onHand(warehouse, trackedProduct, null)).isEqualByComparingTo("0");
    }

    // ---------------------------------------------------------------- BatchQuery

    @Test
    @DisplayName("existsAndActive is true only for an ACTIVE batch")
    void existsAndActive() {
        assertThat(batchQuery.existsAndActive(batch)).isTrue();
        assertThat(batchQuery.existsAndActive(blockedBatch)).isFalse();
        assertThat(batchQuery.existsAndActive(UUID.randomUUID())).isFalse();
    }

    @Test
    @DisplayName("findById resolves a real batch and is empty for an unknown one")
    void findById() {
        assertThat(batchQuery.findById(batch)).isPresent()
                .get().extracting(view -> view.productId()).isEqualTo(trackedProduct);
        assertThat(batchQuery.findById(UUID.randomUUID())).isEmpty();
    }

    // ---------------------------------------------------------------- BatchCommand

    @Test
    @DisplayName("createIfAbsent derives expiresOn from the product's own shelf life when omitted")
    void createIfAbsentDerivesExpiryFromShelfLife() {
        LocalDate manufacturedOn = LocalDate.of(2026, 1, 1);
        BatchView created = batchCommand.createIfAbsent(trackedProduct, unique("DAYLOT"),
                manufacturedOn, null);

        assertThat(created.manufacturedOn()).isEqualTo(manufacturedOn);
        // trackedProduct was seeded with shelf_life_days = 7.
        assertThat(created.expiresOn()).isEqualTo(manufacturedOn.plusDays(7));
    }

    @Test
    @DisplayName("createIfAbsent honours an explicit expiresOn rather than deriving one")
    void createIfAbsentHonoursExplicitExpiry() {
        LocalDate manufacturedOn = LocalDate.of(2026, 1, 1);
        LocalDate expiresOn = LocalDate.of(2026, 6, 1);
        BatchView created = batchCommand.createIfAbsent(trackedProduct, unique("EXP"),
                manufacturedOn, expiresOn);

        assertThat(created.expiresOn()).isEqualTo(expiresOn);
    }

    @Test
    @DisplayName("createIfAbsent leaves expiresOn null when manufacturedOn is also absent — nothing to derive from")
    void createIfAbsentNoManufacturedDateMeansNoExpiry() {
        BatchView created = batchCommand.createIfAbsent(trackedProduct, unique("NODATE"), null, null);

        assertThat(created.manufacturedOn()).isNull();
        assertThat(created.expiresOn()).isNull();
    }

    @Test
    @DisplayName("createIfAbsent is idempotent on (productId, batchNo) — a second call with the same "
            + "attributes returns the same row, creates nothing new")
    void createIfAbsentIsIdempotent() {
        String batchNo = unique("IDEM");
        LocalDate manufacturedOn = LocalDate.of(2026, 2, 1);
        LocalDate expiresOn = LocalDate.of(2026, 3, 1);

        BatchView first = batchCommand.createIfAbsent(trackedProduct, batchNo, manufacturedOn, expiresOn);
        BatchView second = batchCommand.createIfAbsent(trackedProduct, batchNo, manufacturedOn, expiresOn);

        assertThat(second.id()).isEqualTo(first.id());
        Integer count = jdbc.queryForObject(
                "select count(*) from inventory.batch where product_id = ? and batch_no = ?",
                Integer.class, trackedProduct, batchNo);
        assertThat(count).isEqualTo(1);
    }

    @Test
    @DisplayName("createIfAbsent refuses a second caller's different expiry rather than silently discarding it")
    void createIfAbsentRefusesAttributeMismatch() {
        String batchNo = unique("MISMATCH");
        batchCommand.createIfAbsent(trackedProduct, batchNo, LocalDate.of(2026, 2, 1),
                LocalDate.of(2026, 3, 1));

        assertThatThrownBy(() -> batchCommand.createIfAbsent(trackedProduct, batchNo,
                LocalDate.of(2026, 2, 1), LocalDate.of(2026, 4, 1)))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).errorCode().code())
                .isEqualTo("INVENTORY.BATCH_ATTRIBUTES_MISMATCH");
    }
}
