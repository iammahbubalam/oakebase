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

    private static final String GET_LOCK_TIMEOUT = "SELECT current_setting('lock_timeout')";
    private static final String SET_LOCK_TIMEOUT = "SELECT set_config('lock_timeout', ?, true)";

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
        // other document number in this series indefinitely.
        //
        // set_config(..., true) is used instead of a bare SET LOCAL for the *restore* below, not
        // for this line — the two are otherwise equivalent. This narrowed timeout must not survive
        // past the row lock it exists to bound: SET LOCAL reverts only at commit/rollback, not at
        // the next statement, so it used to apply to the rest of this whole caller's transaction —
        // every later stock/reservation/journal lock this same command waits on inherited the same
        // 5-second ceiling, turning ordinary contention into a raw 500 COMMON.UNEXPECTED instead of
        // a normal wait (module-auditor/definition-of-done-auditor, third pass, live: a delivery on
        // a row a second connection held for 8s died at ~5s, while a confirm on the same row waited
        // the full 8s and succeeded — the exact difference this fix removes). Captured before the
        // narrowed value is applied, and put back immediately after the row is locked.
        String previousLockTimeout = jdbc.queryForObject(GET_LOCK_TIMEOUT, String.class);
        jdbc.execute("SET LOCAL lock_timeout = '5s'");
        Long current = jdbc.queryForObject(LOCK_AND_READ, Long.class,
                ref.scopeId(), ref.series(), ref.periodKey());
        // set_config(...) is a SELECT-shaped call (it returns the value it just set) — queryForObject,
        // not update: JdbcTemplate.update() runs executeUpdate(), which JDBC forbids for a statement
        // that returns a result set ("A result was returned when none was expected").
        jdbc.queryForObject(SET_LOCK_TIMEOUT, String.class, previousLockTimeout);
        jdbc.update(ADVANCE, ref.scopeId(), ref.series(), ref.periodKey());
        return current;
    }
}
