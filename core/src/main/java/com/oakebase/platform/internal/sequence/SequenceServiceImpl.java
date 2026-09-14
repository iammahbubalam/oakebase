package com.oakebase.platform.internal.sequence;

import com.oakebase.platform.api.sequence.SequenceRef;
import com.oakebase.platform.api.sequence.SequenceService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Not {@code @Transactional} — deliberately. It joins the caller's transaction so the counter row
 * lock is held until the caller commits. Calling it with no transaction active would autocommit
 * each statement and release the lock immediately, letting two callers take the same value; that
 * is a programming error, so it throws {@link IllegalStateException}, not a domain exception —
 * the same shape as {@code IdempotencyGuardImpl}.
 */
@Component
class SequenceServiceImpl implements SequenceService {

    private static final String INSERT_IF_ABSENT = """
            INSERT INTO platform.document_sequence (branch_id, series, period_key, prefix)
            VALUES (?, ?, ?, ?)
            ON CONFLICT DO NOTHING
            """;
    private static final String LOCK_AND_READ = """
            SELECT next_value FROM platform.document_sequence
            WHERE branch_id = ? AND series = ? AND period_key = ?
            FOR UPDATE
            """;
    private static final String ADVANCE = """
            UPDATE platform.document_sequence
            SET next_value = next_value + 1, updated_at = now()
            WHERE branch_id = ? AND series = ? AND period_key = ?
            """;

    private final JdbcTemplate jdbc;

    SequenceServiceImpl(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public long nextValue(SequenceRef ref) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException(
                    "SequenceService.nextValue must be called inside a transaction — the counter "
                            + "row lock has to be held until the document that uses the value commits");
        }

        jdbc.update(INSERT_IF_ABSENT, ref.scopeId(), ref.series(), ref.periodKey(), ref.prefix());
        // Bounds the FOR UPDATE wait below — a stalled caller must not be able to block every
        // other document number in this series indefinitely. SET LOCAL is transaction-scoped and
        // reverts on its own at commit/rollback.
        jdbc.execute("SET LOCAL lock_timeout = '5s'");
        Long current = jdbc.queryForObject(LOCK_AND_READ, Long.class,
                ref.scopeId(), ref.series(), ref.periodKey());
        jdbc.update(ADVANCE, ref.scopeId(), ref.series(), ref.periodKey());
        return current;
    }
}
