package com.oakebase.inventory;

import com.oakebase.inventory.api.command.ReservationService;
import com.oakebase.inventory.api.command.ReserveStockCommand;
import com.oakebase.inventory.api.type.AdjustmentReason;
import com.oakebase.inventory.internal.service.InventoryService;
import com.oakebase.inventory.internal.service.StockTransferService;
import com.oakebase.inventory.internal.service.command.AdjustStockCommand;
import com.oakebase.inventory.internal.service.command.TransferStockCommand;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.security.CurrentUser;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Test 4: two concurrent writers for the last unit — exactly one succeeds, the other gets
 * {@code 409 INSUFFICIENT_STOCK}, and on-hand never goes negative. Same
 * {@code CountDownLatch}-synchronised-start pattern already used for the idempotency and price-race
 * concurrency tests in this codebase (see {@code IdempotencyGuardIT}).
 *
 * <p>Calls {@link InventoryService} directly rather than through HTTP: two {@code MockMvc} threads
 * sharing one servlet container add nothing to what is under test here (row locking inside one
 * transaction), and remove control over exactly when each thread's transaction starts — the one
 * thing a {@code CountDownLatch} start needs to be precise about.
 */
@DisplayName("inventory concurrency")
class InventoryConcurrencyIT extends AbstractIntegrationTest {

    @Autowired
    private InventoryService inventory;

    @Autowired
    private StockTransferService transfers;

    @Autowired
    private ReservationService reservationService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private List<PrincipalResolver> resolvers;

    private UUID organization;
    private UUID transit;
    private UUID stockLocation;
    private UUID stockLocationA;
    private UUID stockLocationB;
    private UUID product;
    private CurrentUser currentUser;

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
                INSERT INTO organization.organization (code, name) VALUES (?, 'Race Co') RETURNING id
                """, UUID.class, unique("RO"));
        TestIdentities.withBooks(jdbc, organization);
        transit = TestIdentities.transitLocation(jdbc, organization);
        stockLocation = stockLocation();
        stockLocationA = stockLocation();
        stockLocationB = stockLocation();

        UUID uom = jdbc.queryForObject("""
                INSERT INTO catalog.uom (code, name) VALUES (?, 'Kilogram') RETURNING id
                """, UUID.class, unique("KG"));
        product = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id)
                VALUES (?, ?, 'Milk', ?) RETURNING id
                """, UUID.class, organization, unique("MILK"), uom);

        // Every InventoryService call authorizes; a super admin passes every check so this class
        // is free to test only the concurrency mechanism, not authorization — same reasoning
        // OrganizationApiIT gives for using a super admin throughout.
        UUID account = TestIdentities.superAdmin(jdbc);
        currentUser = resolver().resolve(account).orElseThrow();
        authenticateCurrentThread();
    }

    private UUID stockLocation() {
        return TestIdentities.locationOf(jdbc, "WAREHOUSE", organization, unique("WH"), "Store", null, false);
    }

    private PrincipalResolver resolver() {
        return resolvers.stream()
                .filter(r -> r.type() == PrincipalType.STAFF)
                .findFirst()
                .orElseThrow();
    }

    /**
     * {@code SecurityContextHolder}'s default strategy is thread-local — a worker thread does not
     * inherit the test thread's authentication, so each one authenticates itself before calling
     * the service, exactly as the servlet filter would per-request.
     */
    private void authenticateCurrentThread() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(currentUser, null, List.of()));
    }

    private <T> T inTransaction(java.util.function.Supplier<T> work) {
        return new TransactionTemplate(transactionManager).execute(_ -> work.get());
    }

    /** A distinct idempotency key per call — these tests want the operations to actually race,
     *  not for the second to replay the first. */
    private Object adjust(AdjustStockCommand command) {
        return inventory.adjust(UUID.randomUUID().toString(), command);
    }

    @Test
    @DisplayName("two concurrent issues for the last unit: exactly one succeeds, on-hand never negative")
    void concurrentIssuesForTheLastUnit() throws Exception {
        inTransaction(() -> adjust(new AdjustStockCommand(stockLocation, product, null,
                BigDecimal.ONE, BigDecimal.TEN, AdjustmentReason.OPENING_BALANCE, null, null)));

        CountDownLatch bothReady = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);

        Callable<Object> attempt = () -> {
            authenticateCurrentThread();
            bothReady.countDown();
            go.await();
            try {
                return inTransaction(() -> adjust(new AdjustStockCommand(stockLocation,
                        product, null, BigDecimal.ONE.negate(), BigDecimal.ZERO,
                        AdjustmentReason.RECOUNT, null, null)));
            } catch (DomainException e) {
                return e;
            }
        };

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Object> first = pool.submit(attempt);
            Future<Object> second = pool.submit(attempt);

            assertThat(bothReady.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            Object a = first.get(10, TimeUnit.SECONDS);
            Object b = second.get(10, TimeUnit.SECONDS);

            List<Object> results = List.of(a, b);
            long succeeded = results.stream().filter(r -> !(r instanceof DomainException)).count();
            long failed = results.stream().filter(r -> r instanceof DomainException).count();

            assertThat(succeeded).as("exactly one issue succeeds").isEqualTo(1);
            assertThat(failed).as("exactly one is refused").isEqualTo(1);
            DomainException loser = (DomainException) results.stream()
                    .filter(r -> r instanceof DomainException).findFirst().orElseThrow();
            assertThat(loser.errorCode().code()).isEqualTo("INVENTORY.INSUFFICIENT_STOCK");
        } finally {
            pool.shutdownNow();
        }

        BigDecimal onHand = jdbc.queryForObject("""
                SELECT quantity_on_hand FROM inventory.stock_balance
                WHERE location_id = ? AND product_id = ?
                """, BigDecimal.class, stockLocation, product);
        assertThat(onHand).as("never negative").isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("two transfers in opposite directions on the same product complete without deadlock")
    void oppositeTransfersDoNotDeadlock() throws Exception {
        inTransaction(() -> adjust(new AdjustStockCommand(stockLocationA, product, null,
                new BigDecimal("100"), BigDecimal.TEN, AdjustmentReason.OPENING_BALANCE, null, null)));
        inTransaction(() -> adjust(new AdjustStockCommand(stockLocationB, product, null,
                new BigDecimal("100"), BigDecimal.TEN, AdjustmentReason.OPENING_BALANCE, null, null)));

        CountDownLatch bothReady = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);

        Callable<Object> aToB = () -> {
            authenticateCurrentThread();
            bothReady.countDown();
            go.await();
            return inTransaction(() -> transfers.transfer(UUID.randomUUID().toString(),
                    new TransferStockCommand(product, null, BigDecimal.ONE, stockLocationA, stockLocationB, null)));
        };
        Callable<Object> bToA = () -> {
            authenticateCurrentThread();
            bothReady.countDown();
            go.await();
            return inTransaction(() -> transfers.transfer(UUID.randomUUID().toString(),
                    new TransferStockCommand(product, null, BigDecimal.ONE, stockLocationB, stockLocationA, null)));
        };

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Object> f1 = pool.submit(aToB);
            Future<Object> f2 = pool.submit(bToA);

            assertThat(bothReady.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            // The proof is that both complete at all within the timeout — a deadlock would hang
            // here until Postgres's own deadlock detector kills one, which is the failure this
            // test exists to catch happening in the first place.
            f1.get(10, TimeUnit.SECONDS);
            f2.get(10, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        BigDecimal onHandA = jdbc.queryForObject("""
                SELECT quantity_on_hand FROM inventory.stock_balance
                WHERE location_id = ? AND product_id = ?
                """, BigDecimal.class, stockLocationA, product);
        BigDecimal onHandB = jdbc.queryForObject("""
                SELECT quantity_on_hand FROM inventory.stock_balance
                WHERE location_id = ? AND product_id = ?
                """, BigDecimal.class, stockLocationB, product);
        // Net effect of +1 A->B and +1 B->A is zero change to each side.
        assertThat(onHandA).isEqualByComparingTo("100");
        assertThat(onHandB).isEqualByComparingTo("100");
    }

    @Test
    @DisplayName("two concurrent first-ever movements for one triple: both succeed, balance is their sum")
    void concurrentFirstEverMovementsForOneTriple() throws Exception {
        // No opening balance — the balance row does not exist yet, so this races the ON CONFLICT
        // DO NOTHING create path in lockOrCreateBalance.
        CountDownLatch bothReady = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);

        Callable<Object> attempt = () -> {
            authenticateCurrentThread();
            bothReady.countDown();
            go.await();
            try {
                return inTransaction(() -> adjust(new AdjustStockCommand(stockLocation, product, null,
                        new BigDecimal("10"), BigDecimal.TEN, AdjustmentReason.OPENING_BALANCE, null, null)));
            } catch (RuntimeException e) {
                return e;
            }
        };

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Object> first = pool.submit(attempt);
            Future<Object> second = pool.submit(attempt);
            assertThat(bothReady.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            Object a = first.get(10, TimeUnit.SECONDS);
            Object b = second.get(10, TimeUnit.SECONDS);
            assertThat(a).as("neither first-ever movement fails").isNotInstanceOf(RuntimeException.class);
            assertThat(b).as("neither first-ever movement fails").isNotInstanceOf(RuntimeException.class);
        } finally {
            pool.shutdownNow();
        }

        BigDecimal onHand = jdbc.queryForObject("""
                SELECT quantity_on_hand FROM inventory.stock_balance
                WHERE location_id = ? AND product_id = ?
                """, BigDecimal.class, stockLocation, product);
        assertThat(onHand).as("both 10s landed").isEqualByComparingTo("20");
    }

    /** Plan 11's own instance of test 4: two concurrent reserve() calls for the last unit. */
    private Object reserve(ReserveStockCommand command) {
        return reservationService.reserve(command);
    }

    @Test
    @DisplayName("two concurrent reserve() calls for the last unit: exactly one succeeds, reserved never exceeds on-hand")
    void concurrentReservationsForTheLastUnit() throws Exception {
        inTransaction(() -> adjust(new AdjustStockCommand(stockLocation, product, null,
                BigDecimal.TEN, BigDecimal.ONE, AdjustmentReason.OPENING_BALANCE, null, null)));

        CountDownLatch bothReady = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);

        Callable<Object> attempt = () -> {
            authenticateCurrentThread();
            bothReady.countDown();
            go.await();
            try {
                return inTransaction(() -> reserve(new ReserveStockCommand(stockLocation, product, null,
                        BigDecimal.TEN, "SALES_ORDER", UUID.randomUUID(), UUID.randomUUID(),
                        java.time.Instant.now().plusSeconds(3600))));
            } catch (DomainException e) {
                return e;
            }
        };

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Object> first = pool.submit(attempt);
            Future<Object> second = pool.submit(attempt);

            assertThat(bothReady.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            Object a = first.get(10, TimeUnit.SECONDS);
            Object b = second.get(10, TimeUnit.SECONDS);

            List<Object> results = List.of(a, b);
            long succeeded = results.stream().filter(r -> !(r instanceof DomainException)).count();
            long failed = results.stream().filter(r -> r instanceof DomainException).count();

            assertThat(succeeded).as("exactly one reservation succeeds").isEqualTo(1);
            assertThat(failed).as("exactly one is refused").isEqualTo(1);
            DomainException loser = (DomainException) results.stream()
                    .filter(r -> r instanceof DomainException).findFirst().orElseThrow();
            assertThat(loser.errorCode().code()).isEqualTo("INVENTORY.INSUFFICIENT_STOCK");
        } finally {
            pool.shutdownNow();
        }

        BigDecimal onHand = jdbc.queryForObject("""
                SELECT quantity_on_hand FROM inventory.stock_balance
                WHERE location_id = ? AND product_id = ?
                """, BigDecimal.class, stockLocation, product);
        BigDecimal reserved = jdbc.queryForObject("""
                SELECT quantity_reserved FROM inventory.stock_balance
                WHERE location_id = ? AND product_id = ?
                """, BigDecimal.class, stockLocation, product);
        assertThat(reserved).as("reserved never exceeds on-hand").isLessThanOrEqualTo(onHand);
        assertThat(reserved).isEqualByComparingTo("10");
    }

    @Autowired
    private javax.sql.DataSource dataSource;

    private int lockWaiters() {
        return jdbc.queryForObject("""
                select count(*) from pg_stat_activity
                where wait_event_type = 'Lock' and datname = current_database()
                  and cardinality(pg_blocking_pids(pid)) > 0
                """, Integer.class);
    }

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
    @DisplayName("plan 17: a reserve() and a loss ADJUSTMENT_OUT on the same balance, reserve forced "
            + "first — they serialise, and the loss still lands, leaving on-hand below the hold")
    void reserveVersusAdjustmentSerialises() throws Exception {
        inTransaction(() -> adjust(new AdjustStockCommand(stockLocation, product, null,
                new BigDecimal("20"), BigDecimal.ONE, AdjustmentReason.OPENING_BALANCE, null, null)));

        ExecutorService pool = Executors.newFixedThreadPool(2);
        // Deterministic, not a latch race: a raw connection holds the balance row; reserve queues
        // on it first, then the adjustment queues behind it, then the row is released. Postgres
        // serves the queue in order, so reserve always runs first — the only order plan 17 changes
        // (adjust-first refuses the reservation, as it always did). An earlier latch version let
        // adjust win every time in practice and passed with plan 17 reverted.
        try (java.sql.Connection blocker = dataSource.getConnection()) {
            blocker.setAutoCommit(false);
            try (java.sql.PreparedStatement ps = blocker.prepareStatement("""
                    select 1 from inventory.stock_balance
                    where location_id = ? and product_id = ? for update""")) {
                ps.setObject(1, stockLocation);
                ps.setObject(2, product);
                ps.executeQuery();
            }
            Future<Object> reserveFuture = pool.submit(() -> {
                authenticateCurrentThread();
                return inTransaction(() -> reserve(new ReserveStockCommand(stockLocation, product, null,
                        new BigDecimal("15"), "SALES_ORDER", UUID.randomUUID(), UUID.randomUUID(),
                        java.time.Instant.now().plusSeconds(3600))));
            });
            awaitWaiters(1);
            Future<Object> adjustFuture = pool.submit(() -> {
                authenticateCurrentThread();
                return inTransaction(() -> adjust(new AdjustStockCommand(stockLocation, product, null,
                        new BigDecimal("-10"), BigDecimal.ZERO, AdjustmentReason.WASTAGE, null, null)));
            });
            awaitWaiters(2);
            blocker.rollback();

            reserveFuture.get(10, TimeUnit.SECONDS);
            adjustFuture.get(10, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        BigDecimal onHand = jdbc.queryForObject("""
                SELECT quantity_on_hand FROM inventory.stock_balance
                WHERE location_id = ? AND product_id = ?
                """, BigDecimal.class, stockLocation, product);
        BigDecimal reserved = jdbc.queryForObject("""
                SELECT quantity_reserved FROM inventory.stock_balance
                WHERE location_id = ? AND product_id = ?
                """, BigDecimal.class, stockLocation, product);
        assertThat(reserved).as("the hold landed first and is untouched").isEqualByComparingTo("15");
        assertThat(onHand).as("the loss landed exactly once, below the hold").isEqualByComparingTo("10");
    }
}
