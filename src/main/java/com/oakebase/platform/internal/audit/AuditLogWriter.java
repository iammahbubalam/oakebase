package com.oakebase.platform.internal.audit;

import com.oakebase.platform.api.audit.AuditLog;
import com.oakebase.platform.api.security.CurrentUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Map;
import java.util.UUID;

/**
 * Writes audit entries, each in a transaction of its own.
 *
 * <p><strong>{@code REQUIRES_NEW}, and that is the whole design.</strong> The entries that matter
 * most describe requests that were <em>refused</em> — a denied permission, a failed sign-in, a
 * detected token reuse — and every one of those paths ends by throwing. Inside the caller's
 * transaction the entry would be rolled back with the rejection, so the log would faithfully record
 * every successful action and silently omit every attack. This is the same trap that hid the
 * lockout counter and the refresh-token family revocation; here it would hide the evidence.
 *
 * <p>Raw SQL rather than an entity. The table is append-only, so there is nothing for Hibernate's
 * dirty checking, identity map or optimistic locking to do — and a JPA entity would imply the row
 * can be loaded and modified, which the database refuses outright.
 *
 * <p>The new transaction is opened with a {@link TransactionTemplate} rather than
 * {@code @Transactional}, because rule 5 puts that annotation only in {@code internal/service} and
 * this is a platform mechanism, not an application service. The rule is worth more intact than
 * with an exception carved out of it, and the explicit template says what is happening anyway.
 *
 * <p>A failure to write an audit entry <strong>never</strong> fails the operation being audited.
 * Losing the record of a stock movement is bad; refusing the movement because the record could not
 * be written is worse, and it turns the audit table into a single point of failure for the system.
 */
@Component
class AuditLogWriter implements AuditLog {

    private static final Logger log = LoggerFactory.getLogger(AuditLogWriter.class);

    private final JdbcTemplate jdbc;
    private final CurrentActor actor;
    private final TransactionTemplate ownTransaction;

    AuditLogWriter(JdbcTemplate jdbc, CurrentActor actor, PlatformTransactionManager transactions) {
        this.jdbc = jdbc;
        this.actor = actor;
        this.ownTransaction = new TransactionTemplate(transactions);
        this.ownTransaction.setPropagationBehavior(
                TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Override
    public void record(String action, String entityType, UUID entityId,
                       Map<String, Object> detail) {
        try {
            ownTransaction.executeWithoutResult(status -> jdbc.update("""
                    INSERT INTO platform.audit_log
                        (actor_id, action, entity_type, entity_id, after_state, correlation_id)
                    VALUES (?, ?, ?, ?, ?::jsonb, ?)
                    """,
                    actor.id(), action, entityType, entityId, Json.of(detail),
                    MDC.get("correlationId")));
        } catch (RuntimeException e) {
            // Never fail the operation being audited. See the class comment.
            log.error("could not write audit entry {} for {}", action, entityType, e);
        }
    }

    /**
     * Who is acting, when anyone is.
     *
     * <p>Null for a failed sign-in — there is no authenticated caller yet, and that is exactly the
     * event worth recording. A separate bean so this class has no reason to know how authentication
     * is represented.
     */
    @Component
    static class CurrentActor {

        UUID id() {
            var authentication = org.springframework.security.core.context.SecurityContextHolder
                    .getContext().getAuthentication();
            if (authentication != null
                    && authentication.getPrincipal() instanceof CurrentUser user) {
                return user.id();
            }
            return null;
        }
    }
}
