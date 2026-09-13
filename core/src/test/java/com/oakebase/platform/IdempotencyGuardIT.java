package com.oakebase.platform;

import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import com.oakebase.platform.api.web.IdempotencyKey;
import com.oakebase.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Direct component test, same shape as {@code AuditLogIT} — no controller, the mechanism is
 * exercised through its own interface. Plan 08.
 *
 * <p>Every call to {@link IdempotencyGuard#execute} here runs inside an explicit
 * {@link TransactionTemplate}, deliberately: that is the shape a real application service call
 * looks like ({@code @Transactional} wrapping the whole command), and it is what makes the
 * claim/operation/completion atomicity this class exists to prove actually observable — calling
 * the guard with no surrounding transaction would auto-commit each JDBC statement individually and
 * prove nothing about the property under test.
 */
@DisplayName("idempotency guard")
class IdempotencyGuardIT extends AbstractIntegrationTest {

    @Autowired
    private IdempotencyGuard idempotency;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbc;

    private static String uniqueKey() {
        return "key-" + UUID.randomUUID();
    }

    private <T> T inTransaction(Supplier<T> work) {
        return new TransactionTemplate(transactionManager).execute(status -> work.get());
    }

    private record ProbeBody(String value) {
    }

    @Nested
    @DisplayName("execute")
    class Execute {

        @Test
        @DisplayName("a fresh key runs the operation and returns replayed=false")
        void freshKeyRuns() {
            AtomicInteger calls = new AtomicInteger();

            IdempotentResult<ProbeBody> result = inTransaction(() -> idempotency.execute(
                    "test.probe", uniqueKey(), Map.of("a", 1), 201, ProbeBody.class,
                    () -> { calls.incrementAndGet(); return new ProbeBody("first"); }));

            assertThat(calls.get()).isEqualTo(1);
            assertThat(result.replayed()).isFalse();
            assertThat(result.status()).isEqualTo(201);
            assertThat(result.body().value()).isEqualTo("first");
        }

        @Test
        @DisplayName("test 5 — same key, same payload, replayed: the operation runs exactly once")
        void sameKeySamePayloadReplays() {
            String key = uniqueKey();
            AtomicInteger calls = new AtomicInteger();
            Supplier<ProbeBody> operation = () -> {
                calls.incrementAndGet();
                return new ProbeBody("only-run-" + calls.get());
            };

            IdempotentResult<ProbeBody> first = inTransaction(() -> idempotency.execute(
                    "test.probe", key, Map.of("a", 1), 201, ProbeBody.class, operation));
            IdempotentResult<ProbeBody> second = inTransaction(() -> idempotency.execute(
                    "test.probe", key, Map.of("a", 1), 201, ProbeBody.class, operation));

            assertThat(calls.get()).as("the operation must run at most once").isEqualTo(1);
            assertThat(first.replayed()).isFalse();
            assertThat(second.replayed()).isTrue();
            assertThat(second.status()).isEqualTo(first.status());
            assertThat(second.body()).isEqualTo(first.body());
        }

        @Test
        @DisplayName("same key, different payload: refused, and the operation does not run again")
        void sameKeyDifferentPayloadConflicts() {
            String key = uniqueKey();
            AtomicInteger calls = new AtomicInteger();

            inTransaction(() -> idempotency.execute("test.probe", key, Map.of("a", 1), 201,
                    ProbeBody.class, () -> { calls.incrementAndGet(); return new ProbeBody("v1"); }));

            assertThatThrownBy(() -> inTransaction(() -> idempotency.execute(
                    "test.probe", key, Map.of("a", 2), 201, ProbeBody.class,
                    () -> { calls.incrementAndGet(); return new ProbeBody("v2"); })))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(CommonError.IDEMPOTENCY_KEY_CONFLICT);

            assertThat(calls.get()).isEqualTo(1);
        }

        @Test
        @DisplayName("a blank key is refused, not silently accepted — a blank key would collapse "
                + "every caller that forgot to send one onto the identical stored response. Found "
                + "by the definition-of-done audit, 2026-09-09.")
        void blankKeyRejected() {
            assertThatThrownBy(() -> inTransaction(() -> idempotency.execute(
                    "test.probe", "", Map.of("a", 1), 201, ProbeBody.class,
                    () -> new ProbeBody("x"))))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("a key longer than the column width is refused with a clean 400, not a raw "
                + "constraint violation")
        void oversizedKeyRejected() {
            String tooLong = "k".repeat(201);

            assertThatThrownBy(() -> inTransaction(() -> idempotency.execute(
                    "test.probe", tooLong, Map.of("a", 1), 201, ProbeBody.class,
                    () -> new ProbeBody("x"))))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(CommonError.VALIDATION_FAILED);
        }

        @Test
        @DisplayName("calling execute with no active transaction fails loudly rather than "
                + "corrupting the key silently — found by the definition-of-done audit, 2026-09-09")
        void noActiveTransactionThrows() {
            assertThatThrownBy(() -> idempotency.execute(
                    "test.probe", uniqueKey(), Map.of("a", 1), 201, ProbeBody.class,
                    () -> new ProbeBody("x")))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("transaction");
        }

        @Test
        @DisplayName("a row seeded not-yet-completed (raw SQL, bypassing the guard) is a conflict — "
                + "the one path IdempotencyGuardImpl's own javadoc says a live caller cannot reach")
        void inFlightRowSeededDirectlyIsAConflict() {
            String endpoint = "test.seeded";
            String key = uniqueKey();

            jdbc.update("""
                    INSERT INTO platform.idempotency_key (endpoint, key_value, request_hash)
                    VALUES (?, ?, 'irrelevant-hash')
                    """, endpoint, key);

            assertThatThrownBy(() -> inTransaction(() -> idempotency.execute(
                    endpoint, key, Map.of("a", 1), 201, ProbeBody.class,
                    () -> new ProbeBody("should-not-run"))))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(CommonError.IDEMPOTENCY_KEY_CONFLICT);
        }

        @Test
        @DisplayName("a failing operation leaves no completed row — a genuine retry runs again")
        void failingOperationRollsBackTheClaim() {
            String key = uniqueKey();
            AtomicInteger calls = new AtomicInteger();

            assertThatThrownBy(() -> inTransaction(() -> idempotency.execute(
                    "test.probe", key, Map.of("a", 1), 201, ProbeBody.class, () -> {
                        calls.incrementAndGet();
                        throw new IllegalStateException("boom");
                    })))
                    .hasMessageContaining("boom");

            assertThat(calls.get()).isEqualTo(1);

            // The claim from the failed attempt must not have survived the rollback, or this
            // second, genuinely fresh attempt would incorrectly see itself as a duplicate.
            IdempotentResult<ProbeBody> retried = inTransaction(() -> idempotency.execute(
                    "test.probe", key, Map.of("a", 1), 201, ProbeBody.class,
                    () -> { calls.incrementAndGet(); return new ProbeBody("succeeded"); }));

            assertThat(calls.get()).isEqualTo(2);
            assertThat(retried.replayed()).isFalse();
        }

        @Test
        @DisplayName("test 4-shaped: two concurrent callers with the same key — the operation "
                + "never runs more than once")
        void concurrentDuplicateRunsAtMostOnce() throws Exception {
            String key = uniqueKey();
            AtomicInteger calls = new AtomicInteger();
            CountDownLatch bothReady = new CountDownLatch(2);
            CountDownLatch go = new CountDownLatch(1);

            Supplier<ProbeBody> operation = () -> {
                calls.incrementAndGet();
                return new ProbeBody("concurrent");
            };

            Callable<IdempotentResult<ProbeBody>> attempt = () -> {
                bothReady.countDown();
                go.await();
                return inTransaction(() -> idempotency.execute(
                        "test.concurrent", key, Map.of("a", 1), 201, ProbeBody.class, operation));
            };

            ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                Future<IdempotentResult<ProbeBody>> first = pool.submit(attempt);
                Future<IdempotentResult<ProbeBody>> second = pool.submit(attempt);

                bothReady.await(5, TimeUnit.SECONDS);
                go.countDown();

                IdempotentResult<ProbeBody> a = first.get(10, TimeUnit.SECONDS);
                IdempotentResult<ProbeBody> b = second.get(10, TimeUnit.SECONDS);

                assertThat(calls.get()).as("never more than one execution, ever").isEqualTo(1);
                // Postgres's unique-index conflict check blocks the loser on the winner's row lock
                // until the winner commits — and the winner's commit only happens after both the
                // claim and the completion update, in the same transaction — so the loser always
                // observes a completed row here, never a mid-flight one. Both callers therefore see
                // the identical result; exactly one of them is the one that actually ran it.
                assertThat(a.body()).isEqualTo(b.body());
                assertThat(a.replayed()).isNotEqualTo(b.replayed());
            } finally {
                pool.shutdownNow();
            }
        }
    }

    @Nested
    @DisplayName("IdempotencyKey.require")
    class RequireHeader {

        @Test
        @DisplayName("blank or absent throws IDEMPOTENCY_KEY_REQUIRED")
        void blankThrows() {
            assertThatThrownBy(() -> IdempotencyKey.require(null))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(CommonError.IDEMPOTENCY_KEY_REQUIRED);
            assertThatThrownBy(() -> IdempotencyKey.require("   "))
                    .isInstanceOf(DomainException.class)
                    .extracting(e -> ((DomainException) e).errorCode())
                    .isEqualTo(CommonError.IDEMPOTENCY_KEY_REQUIRED);
        }

        @Test
        @DisplayName("a real value passes through, trimmed")
        void realValuePasses() {
            assertThat(IdempotencyKey.require("  abc-123  ")).isEqualTo("abc-123");
        }
    }
}
