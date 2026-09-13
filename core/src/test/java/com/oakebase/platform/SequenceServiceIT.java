package com.oakebase.platform;

import com.oakebase.platform.api.sequence.SequenceRef;
import com.oakebase.platform.api.sequence.SequenceService;
import com.oakebase.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Direct component test — no controller, the mechanism is exercised through its own interface,
 * the same shape as {@code IdempotencyGuardIT}. Every {@link SequenceService#nextValue} call runs
 * inside an explicit {@link TransactionTemplate}: that is what a real application service call
 * looks like, and it is what makes the "the lock is held until commit" property observable.
 */
@DisplayName("sequence service")
class SequenceServiceIT extends AbstractIntegrationTest {

    @Autowired
    private SequenceService sequences;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private <T> T inTransaction(java.util.function.Supplier<T> work) {
        return new TransactionTemplate(transactionManager).execute(status -> work.get());
    }

    @Test
    @DisplayName("a fresh series starts at 1 and increments by 1")
    void freshSeriesStartsAtOne() {
        SequenceRef ref = SequenceRef.of(UUID.randomUUID(), "TEST", "T-");

        assertThat(inTransaction(() -> sequences.nextValue(ref))).isEqualTo(1L);
        assertThat(inTransaction(() -> sequences.nextValue(ref))).isEqualTo(2L);
        assertThat(inTransaction(() -> sequences.nextValue(ref))).isEqualTo(3L);
    }

    @Test
    @DisplayName("next() formats prefix + zero-padded value")
    void nextFormats() {
        SequenceRef ref = new SequenceRef(UUID.randomUUID(), "JE", "2026-2027", "JE-2026-");
        assertThat(inTransaction(() -> sequences.next(ref))).isEqualTo("JE-2026-000001");
        assertThat(inTransaction(() -> sequences.next(ref))).isEqualTo("JE-2026-000002");
    }

    @Test
    @DisplayName("distinct (scope, series, periodKey) counters are independent")
    void countersAreIndependent() {
        UUID scope = UUID.randomUUID();
        SequenceRef a = new SequenceRef(scope, "JE", "2026-2027", "");
        SequenceRef b = new SequenceRef(scope, "JE", "2027-2028", "");
        SequenceRef c = new SequenceRef(UUID.randomUUID(), "JE", "2026-2027", "");

        assertThat(inTransaction(() -> sequences.nextValue(a))).isEqualTo(1L);
        assertThat(inTransaction(() -> sequences.nextValue(a))).isEqualTo(2L);
        assertThat(inTransaction(() -> sequences.nextValue(b))).isEqualTo(1L);
        assertThat(inTransaction(() -> sequences.nextValue(c))).isEqualTo(1L);
    }

    @Test
    @DisplayName("refuses to run with no transaction active")
    void refusesWithoutTransaction() {
        assertThatThrownBy(() -> sequences.nextValue(SequenceRef.of(UUID.randomUUID(), "TEST", "")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("transaction");
    }

    @Test
    @DisplayName("concurrent callers on one series get consecutive values — no gap, no duplicate")
    void concurrentCallersGetConsecutiveValues() throws Exception {
        SequenceRef ref = SequenceRef.of(UUID.randomUUID(), "RACE", "R-");
        int callers = 20;

        CountDownLatch ready = new CountDownLatch(callers);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger done = new AtomicInteger();

        Callable<Long> attempt = () -> {
            ready.countDown();
            go.await();
            return inTransaction(() -> {
                long v = sequences.nextValue(ref);
                done.incrementAndGet();
                return v;
            });
        };

        ExecutorService pool = Executors.newFixedThreadPool(callers);
        try {
            List<Future<Long>> futures = new java.util.ArrayList<>();
            for (int i = 0; i < callers; i++) {
                futures.add(pool.submit(attempt));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            Set<Long> values = new java.util.TreeSet<>();
            for (Future<Long> f : futures) {
                values.add(f.get(10, TimeUnit.SECONDS));
            }
            assertThat(values).as("no duplicate").hasSize(callers);
            assertThat(values).as("no gap — exactly 1..N").containsExactlyElementsOf(
                    java.util.stream.LongStream.rangeClosed(1, callers).boxed().toList());
        } finally {
            pool.shutdownNow();
        }
    }
}
