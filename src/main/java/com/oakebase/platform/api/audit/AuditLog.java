package com.oakebase.platform.api.audit;

import java.util.Map;
import java.util.UUID;

/**
 * Records what happened, for a reader who was not there.
 *
 * <p>Append-only at the database — {@code platform.forbid_mutation()} blocks {@code UPDATE} and
 * {@code DELETE} on this table for every role including the owner. An audit log that can be edited
 * by whoever is being audited is a log of what someone wanted you to believe.
 *
 * <p><strong>Written in the same transaction as the thing it describes.</strong> That is a
 * deliberate departure from spec §11.1, which classifies audit as an asynchronous side effect: a
 * durable event is only written after the transaction commits, so a security event on a path that
 * <em>rejects</em> the request — a denied permission, a refused login, a detected token theft —
 * would be rolled back with the rejection and never recorded. The events worth auditing most are
 * precisely the ones that fail.
 *
 * <p>Published from {@code platform} because every module needs it and none may import
 * {@code identity}.
 */
public interface AuditLog {

    /**
     * @param action      {@code MODULE.WHAT_HAPPENED}, past tense — it is a record of a fact
     * @param entityType  what was acted on, for filtering a history by subject
     * @param entityId    nullable: a failed login has no entity, only an attempt
     * @param detail      serialised to {@code after_state}. <strong>Never a password, a token, a
     *                    token hash or a device id.</strong> An audit log is read by more people
     *                    than the table it describes.
     */
    void record(String action, String entityType, UUID entityId, Map<String, Object> detail);

    /** For a security event with no entity — a refused sign-in, a rejected token. */
    default void record(String action, Map<String, Object> detail) {
        record(action, "SECURITY", null, detail);
    }
}
