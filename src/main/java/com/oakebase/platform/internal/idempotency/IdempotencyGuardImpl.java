package com.oakebase.platform.internal.idempotency;

import com.oakebase.platform.api.error.CommonError;
import com.oakebase.platform.api.error.DomainException;
import com.oakebase.platform.api.idempotency.IdempotencyGuard;
import com.oakebase.platform.api.idempotency.IdempotentResult;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.SerializationFeature;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.HexFormat;
import java.util.List;
import java.util.function.Supplier;

/**
 * Claims a row in {@code platform.idempotency_key} ({@code V1__baseline.sql}, unused until this
 * plan), runs the operation at most once, and replays the stored result for a repeat. Plan 08.
 *
 * <p><strong>No {@code @Transactional} here, unlike almost every other platform mechanism —
 * deliberately.</strong> {@code AuditLogWriter} opens {@code REQUIRES_NEW} specifically to escape
 * the caller's transaction, because an audit entry must survive the rollback it is often reporting.
 * This class needs the opposite property: the claim, the operation's effects, and the completion
 * update must commit or roll back together. Spring's transaction synchronization is thread-bound,
 * not annotation-bound, so an ordinary {@code @Component} making ordinary {@code JdbcTemplate}
 * calls simply joins whichever transaction is already active on the thread — as long as this is
 * only ever called from inside an already-{@code @Transactional} application service method (see
 * {@link IdempotencyGuard}'s javadoc), that is exactly the caller's own transaction. Adding
 * {@code @Transactional} here would do nothing useful and would violate rule 5 besides (only
 * {@code internal/service} carries it). {@link #execute} refuses to run at all with no active
 * transaction — see there — rather than silently degrading to autocommit-per-statement, which
 * would let a claim survive a Java-level failure that never rolled anything back in the database.
 */
@Component
class IdempotencyGuardImpl implements IdempotencyGuard {

    /** Matches {@code platform.idempotency_key.endpoint}/{@code .key_value}, both {@code varchar(200)}. */
    private static final int MAX_LENGTH = 200;

    private static final String CLAIM_SQL = """
            INSERT INTO platform.idempotency_key (endpoint, key_value, request_hash)
            VALUES (?, ?, ?)
            ON CONFLICT (endpoint, key_value) DO NOTHING
            """;

    private static final String COMPLETE_SQL = """
            UPDATE platform.idempotency_key
            SET response_status = ?, response_body = ?::jsonb, completed_at = now()
            WHERE endpoint = ? AND key_value = ?
            """;

    private static final String LOOKUP_SQL = """
            SELECT request_hash, response_status, response_body, completed_at
            FROM platform.idempotency_key
            WHERE endpoint = ? AND key_value = ?
            """;

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    /**
     * A separate, canonically-configured mapper used only to compute the request hash — never for
     * storing or replaying a response, where the ordinary injected mapper's usual behaviour is
     * exactly what the rest of the application already expects. Without this, two requests that a
     * caller would call identical — the same fields, differently ordered, or a {@code Map} whose
     * iteration order the JVM does not guarantee — hash differently and the second is refused as a
     * conflict instead of replayed. Found by the definition-of-done audit, 2026-09-09: measured, a
     * payload map with its two entries swapped produced a different hash and a false
     * {@code IDEMPOTENCY_KEY_CONFLICT} for what was, by any caller's reckoning, the same request.
     */
    private final ObjectMapper canonicalJson;

    IdempotencyGuardImpl(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
        this.canonicalJson = json.rebuild()
                .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
                .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                .build();
    }

    @Override
    public <T> IdempotentResult<T> execute(String endpoint, String idempotencyKey,
                                           Object requestPayload, int successStatus,
                                           Class<T> responseType, Supplier<T> operation) {
        requireActiveTransaction();
        endpoint = requireValid(endpoint, "endpoint");
        idempotencyKey = requireValid(idempotencyKey, "idempotencyKey");

        String requestHash = hash(requestPayload);

        // The same atomic-claim pattern PriceListRepository.insertIfAbsent already uses for an
        // analogous race — see plan 08's "Mechanism". A return of 0 means someone else (a genuine
        // retry, or a concurrent duplicate) claimed this key first.
        int claimed = jdbc.update(CLAIM_SQL, endpoint, idempotencyKey, requestHash);

        if (claimed == 0) {
            return replayOrConflict(endpoint, idempotencyKey, requestHash, responseType);
        }

        // Runs inside the same transaction as the claim above. If this throws, the transaction
        // rolls back and takes the claim row with it — a genuine retry after a real failure is not
        // permanently blocked.
        T result = operation.get();

        int completed = jdbc.update(COMPLETE_SQL, successStatus, writeJson(result), endpoint,
                idempotencyKey);
        if (completed != 1) {
            // The unique index guarantees at most one row for this (endpoint, key_value); zero
            // means the claim row this same call just inserted is somehow gone. Should be
            // impossible — a defect assertion, not a business outcome, so it is not a
            // DomainException.
            throw new IllegalStateException(
                    "expected to complete exactly one idempotency_key row, completed " + completed);
        }
        return new IdempotentResult<>(result, successStatus, false);
    }

    /**
     * Guards a misuse, not a caller input — {@code endpoint} and {@code idempotencyKey} are both
     * supplied by the application service, never bound directly from an HTTP request, so this is a
     * programming error rather than a business refusal. {@link IllegalStateException}, not
     * {@link DomainException}: nothing about this should ever reach a real caller, and a
     * {@code DomainException} would suggest otherwise. Found by the definition-of-done audit,
     * 2026-09-09: {@link #execute} used to run happily with no active transaction, in which every
     * statement autocommits on its own — a failing operation would then leave a permanent,
     * unrecoverable claim behind, since there is no transaction left to roll it back. Calling this
     * from outside a transaction is exactly the misuse the class javadoc already warned against;
     * this makes it fail loudly instead of corrupting a key silently.
     */
    private void requireActiveTransaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException(
                    "IdempotencyGuard.execute must be called from inside an already-@Transactional "
                            + "application service method — see the class javadoc. Called with no "
                            + "active transaction, which would let a claim survive a failure that "
                            + "rolled nothing back.");
        }
    }

    /**
     * Guards the public method's own inputs (guide §6.3) rather than trusting the one caller that
     * exists today to always supply a sane value. Found by the definition-of-done audit, 2026-09-09:
     * a blank {@code idempotencyKey} was previously accepted and silently collapsed every caller
     * that forgot to send one onto the identical row — the second such caller received the first
     * caller's stored response, {@code replayed=true}, and its own operation never ran at all. The
     * web-layer {@code IdempotencyKey.require} check does not save this: it guards the one call site
     * that exists today, not this method, which is the one guarantee plan 08 actually promises.
     */
    private String requireValid(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        // Trimmed here, not just at IdempotencyKey.require — that helper guards the one HTTP call
        // site that exists today; this is the one guarantee the interface itself promises, and a
        // future non-HTTP caller (a job, a sync) that skips the header helper must get the same
        // normalisation, or " abc" and "abc" become two distinct claims for one logical retry.
        String trimmed = value.trim();
        if (trimmed.length() > MAX_LENGTH) {
            throw new DomainException(CommonError.VALIDATION_FAILED,
                    field + " must be at most " + MAX_LENGTH + " characters, was "
                            + trimmed.length());
        }
        return trimmed;
    }

    private <T> IdempotentResult<T> replayOrConflict(String endpoint, String idempotencyKey,
                                                      String requestHash, Class<T> responseType) {
        List<StoredRow> found =
                jdbc.query(LOOKUP_SQL, IdempotencyGuardImpl::mapRow, endpoint, idempotencyKey);
        if (found.isEmpty()) {
            // The claim above found the key already taken, but the row is gone by the time we look
            // — should be impossible, since nothing ever deletes these rows. Treat it the same way
            // as "still processing" rather than surfacing an internal error for a state that
            // should not exist: the safe answer is to ask the caller to retry.
            throw stillProcessingOrDifferent();
        }
        StoredRow row = found.get(0);

        // In the calling convention this class enforces (requireActiveTransaction above), a
        // concurrent duplicate's claim INSERT blocks on the unique index's row lock until whoever
        // holds it commits — and that commit only happens after the completion UPDATE runs, in the
        // same transaction. So by the time a blocked caller unblocks and reaches this SELECT, the
        // row it sees has always already completed; this branch cannot fire through the enforced
        // path. It stays as defence in depth against a future change to the calling convention, not
        // because a live caller can reach it today — IdempotencyGuardIT proves that directly by
        // seeding a not-yet-completed row with raw SQL, bypassing the guard's own claim entirely.
        if (row.completedAt() == null) {
            throw stillProcessingOrDifferent();
        }
        if (!requestHash.equals(row.requestHash())) {
            throw stillProcessingOrDifferent();
        }

        T body = readJson(row.responseBody(), responseType);
        return new IdempotentResult<>(body, row.responseStatus(), true);
    }

    private static DomainException stillProcessingOrDifferent() {
        return new DomainException(CommonError.IDEMPOTENCY_KEY_CONFLICT,
                CommonError.IDEMPOTENCY_KEY_CONFLICT.description());
    }

    private String hash(Object payload) {
        try {
            MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
            byte[] digest = sha256.digest(
                    canonicalJson.writeValueAsString(payload).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 is mandated by every JDK distribution; this cannot happen in practice.
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    private String writeJson(Object value) {
        return json.writeValueAsString(value);
    }

    private <T> T readJson(String value, Class<T> type) {
        return json.readValue(value, type);
    }

    private static StoredRow mapRow(ResultSet rs, int rowNum) throws SQLException {
        Timestamp completedAt = rs.getTimestamp("completed_at");
        Integer responseStatus = (Integer) rs.getObject("response_status");
        return new StoredRow(rs.getString("request_hash"), responseStatus,
                rs.getString("response_body"), completedAt);
    }

    private record StoredRow(String requestHash, Integer responseStatus, String responseBody,
                             Timestamp completedAt) {
    }
}
