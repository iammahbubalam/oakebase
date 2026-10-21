package com.oakebase.accounting;

import com.oakebase.accounting.api.command.PostingService;
import com.oakebase.accounting.api.command.SettlementCommand;
import com.oakebase.accounting.api.command.SettlementCommand.Application;
import com.oakebase.accounting.api.command.SettlementCommand.DocumentRef;
import com.oakebase.accounting.api.command.SettlementService;
import com.oakebase.accounting.api.type.PartyType;
import com.oakebase.accounting.api.view.AllocationView;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.security.CurrentUser;
import com.oakebase.platform.api.security.PrincipalResolver;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.support.TestIdentities;
import com.oakebase.support.AbstractIntegrationTest;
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

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The settlement engine's locks, observed with real threads against a real database (core plan 43, X3b). Each test that needs
 * one writer to wait for another holds the first writer's transaction open, proves from {@code pg_stat_activity} that the
 * second is waiting on a lock, then lets the first commit and looks at what the second did - so a lock that is missing, or
 * taken in the wrong order, is a failing test, not a flaky one.
 */
@DisplayName("settlement under concurrency")
class SettlementConcurrencyIT extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private SettlementService settlement;
    @Autowired
    private PostingService posting;
    @Autowired
    private PlatformTransactionManager transactions;
    @Autowired
    private DataSource dataSource;
    @Autowired
    private List<PrincipalResolver> resolvers;

    private LedgerFixture books;
    private TransactionTemplate tx;
    private ExecutorService pool;
    private final UUID customer = UUID.randomUUID();
    private final UUID user = UUID.randomUUID();
    private final Instant earlier = Instant.now().minus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);

    @BeforeEach
    void seed() {
        books = new LedgerFixture(jdbc, "SCC");
        tx = new TransactionTemplate(transactions);
        pool = Executors.newFixedThreadPool(8);
    }

    @AfterEach
    void stop() {
        pool.shutdownNow();
    }

    // ---------------------------------------------------------------- helpers

    private SettlementCommand settle(UUID receiptDoc, Object... invoiceAndAmount) {
        List<Application> applications = new ArrayList<>();
        for (int i = 0; i < invoiceAndAmount.length; i += 2) {
            applications.add(new Application(new DocumentRef("SALES_INVOICE", (UUID) invoiceAndAmount[i]),
                    new BigDecimal((String) invoiceAndAmount[i + 1])));
        }
        return new SettlementCommand(books.organization, PartyType.CUSTOMER, customer, new DocumentRef("RECEIPT", receiptDoc), applications);
    }

    /** A writer that does its work in a transaction, announces it has done it, and keeps the transaction open until released. */
    private final class Holder {
        final CountDownLatch done = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        volatile Throwable failure;
        final Future<Object> outcome;

        Holder(Callable<Object> work) {
            outcome = pool.submit(() -> tx.execute(_ -> {
                Object result = null;
                try {
                    result = work.call();
                } catch (Throwable e) {
                    failure = e;
                    done.countDown();
                    throw new IllegalStateException(e);
                }
                done.countDown();
                try {
                    release.await(60, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return result;
            }));
            try {
                assertThat(done.await(20, TimeUnit.SECONDS)).as("the holder finished its work").isTrue();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            assertThat(failure).as("the holder's own work should not fail").isNull();
        }

        void commit() throws Exception {
            release.countDown();
            outcome.get(20, TimeUnit.SECONDS);
        }
    }

    /** A writer in its own transaction whose refusals (and any other failure) come back as values, after the transaction has ended. */
    private Future<Object> writer(Callable<Object> work) {
        return pool.submit(() -> {
            try {
                return tx.execute(_ -> {
                    try {
                        return work.call();
                    } catch (RuntimeException e) {
                        throw e;
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                });
            } catch (RuntimeException e) {
                return e;
            }
        });
    }

    /** A reversal records who did it, so it needs a signed-in caller on the thread that makes it. */
    private Object reverseAsStaff(UUID entryId) {
        CurrentUser staff = resolvers.stream().filter(r -> r.type() == PrincipalType.STAFF).findFirst().orElseThrow()
                .resolve(TestIdentities.superAdmin(jdbc)).orElseThrow();
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(staff, null, List.of()));
        try {
            return posting.reverse(entryId, Instant.now());
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private int waitingOnLocks() {
        return jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity WHERE datname = current_database() AND wait_event_type = 'Lock'", Integer.class);
    }

    private void waitUntilWaiting(int atLeast) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (waitingOnLocks() < atLeast) {
            assertThat(System.nanoTime()).as("a writer should be waiting on a lock by now").isLessThan(deadline);
            Thread.sleep(25);
        }
    }

    private static String code(Object outcome) {
        assertThat(outcome).as("a refusal, not a result or a crash").isInstanceOf(DomainException.class);
        return ((DomainException) outcome).errorCode().code();
    }

    // ---------------------------------------------------------------- settle against settle

    @Test
    @DisplayName("one receipt, two writers, two invoices: the second waits for the first, re-reads, and is refused cleanly when the money is gone")
    void secondWriterSeesTheFirstsMatches() throws Exception {
        UUID invoiceA = UUID.randomUUID(), invoiceB = UUID.randomUUID(), receiptDoc = UUID.randomUUID();
        books.invoice(invoiceA, customer, "500", earlier);
        books.invoice(invoiceB, customer, "500", earlier);
        books.receipt(receiptDoc, customer, "100", earlier);

        Holder first = new Holder(() -> settlement.settle(settle(receiptDoc, invoiceA, "60"), user));
        Future<Object> second = writer(() -> settlement.settle(settle(receiptDoc, invoiceB, "60"), user));
        waitUntilWaiting(1);
        assertThat(second.isDone()).as("the second writer waits for the first's locks").isFalse();
        first.commit();

        assertThat(code(second.get(20, TimeUnit.SECONDS))).isEqualTo("ACCOUNTING.ALLOCATION_EXCEEDS_OPEN");
        assertThat(jdbc.queryForObject("SELECT sum(amount) FROM accounting.live_allocation WHERE organization_id = ?", BigDecimal.class, books.organization))
                .isEqualByComparingTo("60");
    }

    @Test
    @DisplayName("the same race when the receipt covers both: the second waits, then succeeds - nothing lost, nothing doubled")
    void secondWriterProceedsWhenThereIsEnough() throws Exception {
        UUID invoiceA = UUID.randomUUID(), invoiceB = UUID.randomUUID(), receiptDoc = UUID.randomUUID();
        books.invoice(invoiceA, customer, "500", earlier);
        books.invoice(invoiceB, customer, "500", earlier);
        books.receipt(receiptDoc, customer, "120", earlier);

        Holder first = new Holder(() -> settlement.settle(settle(receiptDoc, invoiceA, "60"), user));
        Future<Object> second = writer(() -> settlement.settle(settle(receiptDoc, invoiceB, "60"), user));
        waitUntilWaiting(1);
        first.commit();

        assertThat(second.get(20, TimeUnit.SECONDS)).isInstanceOf(List.class);
        assertThat(jdbc.queryForObject("SELECT sum(amount) FROM accounting.live_allocation WHERE organization_id = ?", BigDecimal.class, books.organization))
                .isEqualByComparingTo("120");
    }

    @Test
    @DisplayName("two receipts, one invoice: the second waits and is refused with what the invoice has left")
    void twoReceiptsOneInvoice() throws Exception {
        UUID invoice = UUID.randomUUID(), r1 = UUID.randomUUID(), r2 = UUID.randomUUID();
        books.invoice(invoice, customer, "100", earlier);
        books.receipt(r1, customer, "70", earlier);
        books.receipt(r2, customer, "70", earlier);

        Holder first = new Holder(() -> settlement.settle(settle(r1, invoice, "70"), user));
        Future<Object> second = writer(() -> settlement.settle(settle(r2, invoice, "70"), user));
        waitUntilWaiting(1);
        first.commit();

        assertThat(code(second.get(20, TimeUnit.SECONDS))).isEqualTo("ACCOUNTING.ALLOCATION_EXCEEDS_REMAINING_BALANCE");
        assertThat(jdbc.queryForObject("SELECT sum(amount) FROM accounting.live_allocation WHERE organization_id = ?", BigDecimal.class, books.organization))
                .isEqualByComparingTo("70");
    }

    @Test
    @DisplayName("six receipts race for three invoices with the applications in different orders: no deadlock, nothing over-matched, and every outcome is a success or a clean refusal")
    void manyWritersManyBills() throws Exception {
        List<UUID> invoices = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        invoices.forEach(doc -> books.invoice(doc, customer, "120", earlier));
        List<UUID> receipts = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            UUID doc = UUID.randomUUID();
            books.receipt(doc, customer, "100", earlier);
            receipts.add(doc);
        }
        CyclicBarrier start = new CyclicBarrier(receipts.size());
        List<Future<Object>> outcomes = new ArrayList<>();
        for (int i = 0; i < receipts.size(); i++) {
            UUID receiptDoc = receipts.get(i);
            List<UUID> order = new ArrayList<>(invoices);
            Collections.rotate(order, i);
            if (i % 2 == 1) {
                Collections.reverse(order);
            }
            outcomes.add(writer(() -> {
                start.await(20, TimeUnit.SECONDS);
                return settlement.settle(settle(receiptDoc, order.get(0), "30", order.get(1), "30", order.get(2), "30"), user);
            }));
        }

        int succeeded = 0;
        for (Future<Object> outcome : outcomes) {
            Object result = outcome.get(60, TimeUnit.SECONDS);
            if (result instanceof DomainException refusal) {
                assertThat(refusal.errorCode().code()).isEqualTo("ACCOUNTING.ALLOCATION_EXCEEDS_REMAINING_BALANCE");
            } else {
                assertThat(result).as("no deadlock, no database error").isInstanceOf(List.class);
                succeeded++;
            }
        }
        assertThat(succeeded).as("120 per invoice fits four writers of 30").isEqualTo(4);
        assertThat(jdbc.queryForList("""
                SELECT sum(x.amount) FROM accounting.live_allocation x JOIN accounting.journal_line l ON l.id = x.debit_line_id
                WHERE x.organization_id = ? GROUP BY l.id""", BigDecimal.class, books.organization))
                .allSatisfy(total -> assertThat(total).isLessThanOrEqualTo(new BigDecimal("120")));
        assertThat(jdbc.queryForObject("SELECT sum(amount) FROM accounting.live_allocation WHERE organization_id = ?", BigDecimal.class, books.organization))
                .isEqualByComparingTo(String.valueOf(succeeded * 90));
    }

    // ---------------------------------------------------------------- undo

    @Test
    @DisplayName("two writers undo the same match: one wins, the other is told it was already undone - no database error, one undo row")
    void doubleUnapply() throws Exception {
        UUID invoice = UUID.randomUUID(), receiptDoc = UUID.randomUUID();
        books.invoice(invoice, customer, "100", earlier);
        books.receipt(receiptDoc, customer, "100", earlier);
        UUID match = settlement.settle(settle(receiptDoc, invoice, "100"), user).getFirst().id();

        Holder first = new Holder(() -> settlement.unapply(books.organization, match, user));
        Future<Object> second = writer(() -> settlement.unapply(books.organization, match, user));
        waitUntilWaiting(1);
        first.commit();

        assertThat(code(second.get(20, TimeUnit.SECONDS))).isEqualTo("ACCOUNTING.ALLOCATION_ALREADY_UNAPPLIED");
        assertThat(books.allocationRows()).isEqualTo(2);
    }

    @Test
    @DisplayName("a new match for a bill whose match is being undone waits for the undo and then succeeds - it does not act on the stale 'fully paid'")
    void settleWaitsForAnUndoOfTheSameBill() throws Exception {
        UUID invoice = UUID.randomUUID(), r1 = UUID.randomUUID(), r2 = UUID.randomUUID();
        books.invoice(invoice, customer, "100", earlier);
        books.receipt(r1, customer, "100", earlier);
        books.receipt(r2, customer, "100", earlier);
        UUID match = settlement.settle(settle(r1, invoice, "100"), user).getFirst().id();

        Holder undo = new Holder(() -> settlement.unapply(books.organization, match, user));
        Future<Object> settle = writer(() -> settlement.settle(settle(r2, invoice, "100"), user));
        waitUntilWaiting(1);
        assertThat(settle.isDone()).as("it waits for the undo instead of reading the bill as still paid").isFalse();
        undo.commit();

        assertThat(settle.get(20, TimeUnit.SECONDS)).isInstanceOf(List.class);
        assertThat(books.liveAllocations()).isEqualTo(1);
    }

    @Test
    @DisplayName("a new match using money whose match is being undone waits for the undo and then succeeds")
    void settleWaitsForAnUndoOfTheSameMoney() throws Exception {
        UUID invoice = UUID.randomUUID(), other = UUID.randomUUID(), receiptDoc = UUID.randomUUID();
        books.invoice(invoice, customer, "100", earlier);
        books.invoice(other, customer, "100", earlier);
        books.receipt(receiptDoc, customer, "100", earlier);
        UUID match = settlement.settle(settle(receiptDoc, invoice, "100"), user).getFirst().id();

        Holder undo = new Holder(() -> settlement.unapply(books.organization, match, user));
        Future<Object> settle = writer(() -> settlement.settle(settle(receiptDoc, other, "100"), user));
        waitUntilWaiting(1);
        assertThat(settle.isDone()).as("it waits for the undo instead of reading the receipt as used up").isFalse();
        undo.commit();

        assertThat(settle.get(20, TimeUnit.SECONDS)).isInstanceOf(List.class);
    }

    @Test
    @DisplayName("an undo and a new match over the same two lines, started in opposite orders, cannot deadlock: both take the bill's line before the money's")
    void unapplyAndSettleLockInTheSameOrder() throws Exception {
        UUID invoice = UUID.randomUUID(), receiptDoc = UUID.randomUUID();
        UUID invoiceEntry = books.invoice(invoice, customer, "500", earlier);
        UUID receiptEntry = books.receipt(receiptDoc, customer, "300", earlier);
        UUID match = settlement.settle(settle(receiptDoc, invoice, "100"), user).getFirst().id();
        UUID receiptLine = jdbc.queryForObject("SELECT id FROM accounting.journal_line WHERE journal_entry_id = ? AND credit > 0 AND party_id IS NOT NULL",
                UUID.class, receiptEntry);

        // Someone holds the money's line. The undo starts first and reaches it; the new match starts second.
        try (Connection holder = dataSource.getConnection()) {
            holder.setAutoCommit(false);
            try (PreparedStatement lock = holder.prepareStatement("SELECT id FROM accounting.journal_line WHERE id = ? FOR NO KEY UPDATE")) {
                lock.setObject(1, receiptLine);
                lock.execute();
            }
            int before = waitingOnLocks();
            Future<Object> undo = writer(() -> settlement.unapply(books.organization, match, user));
            waitUntilWaiting(before + 1);
            Future<Object> again = writer(() -> settlement.settle(settle(receiptDoc, invoice, "100"), user));
            waitUntilWaiting(before + 2);
            holder.rollback();

            assertThat(undo.get(30, TimeUnit.SECONDS)).as("the undo goes through").isInstanceOf(AllocationView.class);
            assertThat(again.get(30, TimeUnit.SECONDS)).as("so does the new match - no deadlock between them").isInstanceOf(List.class);
        }
        assertThat(books.liveAllocations()).isEqualTo(1);
        assertThat(invoiceEntry).isNotNull();
    }

    @Test
    @DisplayName("undoing one match while the same receipt settles another invoice, many times over: neither is ever lost to a deadlock")
    void unapplyWhileSettlingStress() throws Exception {
        for (int round = 0; round < 12; round++) {
            UUID invoice = UUID.randomUUID(), other = UUID.randomUUID(), receiptDoc = UUID.randomUUID();
            books.invoice(invoice, customer, "200", earlier);
            books.invoice(other, customer, "200", earlier);
            books.receipt(receiptDoc, customer, "300", earlier);
            UUID match = settlement.settle(settle(receiptDoc, invoice, "100"), user).getFirst().id();
            CyclicBarrier start = new CyclicBarrier(2);
            Future<Object> undo = writer(() -> {
                start.await(20, TimeUnit.SECONDS);
                return settlement.unapply(books.organization, match, user);
            });
            Future<Object> settle = writer(() -> {
                start.await(20, TimeUnit.SECONDS);
                return settlement.settle(settle(receiptDoc, other, "150"), user);
            });

            assertThat(undo.get(30, TimeUnit.SECONDS)).as("round " + round).isInstanceOf(AllocationView.class);
            assertThat(settle.get(30, TimeUnit.SECONDS)).as("round " + round).isInstanceOf(List.class);
        }
    }

    // ---------------------------------------------------------------- settle against reverse

    @Test
    @DisplayName("a reversal of an invoice that is being settled waits for the settlement and is then refused")
    void reversalWaitsForSettlement() throws Exception {
        UUID invoice = UUID.randomUUID(), receiptDoc = UUID.randomUUID();
        UUID invoiceEntry = books.entry("ADJUSTMENT", invoice, earlier,
                LedgerFixture.Leg.debit(books.ar, "100").forCustomer(customer), LedgerFixture.Leg.credit(books.revenue, "100"));
        books.receipt(receiptDoc, customer, "100", earlier);

        Holder first = new Holder(() -> settlement.settle(new SettlementCommand(books.organization, PartyType.CUSTOMER, customer,
                new DocumentRef("RECEIPT", receiptDoc), List.of(new Application(new DocumentRef("ADJUSTMENT", invoice), new BigDecimal("100")))), user));
        Future<Object> reverse = writer(() -> reverseAsStaff(invoiceEntry));
        waitUntilWaiting(1);
        first.commit();

        assertThat(code(reverse.get(20, TimeUnit.SECONDS))).isEqualTo("ACCOUNTING.ENTRY_HAS_ALLOCATIONS");
    }

    @Test
    @DisplayName("a settlement of an invoice that is being reversed waits for the reversal and is then refused")
    void settlementWaitsForReversal() throws Exception {
        UUID invoice = UUID.randomUUID(), receiptDoc = UUID.randomUUID();
        UUID invoiceEntry = books.entry("ADJUSTMENT", invoice, earlier,
                LedgerFixture.Leg.debit(books.ar, "100").forCustomer(customer), LedgerFixture.Leg.credit(books.revenue, "100"));
        books.receipt(receiptDoc, customer, "100", earlier);

        Holder first = new Holder(() -> reverseAsStaff(invoiceEntry));
        Future<Object> settle = writer(() -> settlement.settle(new SettlementCommand(books.organization, PartyType.CUSTOMER, customer,
                new DocumentRef("RECEIPT", receiptDoc), List.of(new Application(new DocumentRef("ADJUSTMENT", invoice), new BigDecimal("100")))), user));
        waitUntilWaiting(1);
        first.commit();

        assertThat(code(settle.get(20, TimeUnit.SECONDS))).isEqualTo("ACCOUNTING.ALREADY_REVERSED");
        assertThat(books.allocationRows()).isZero();
    }
}
