package com.oakebase.platform;

import com.oakebase.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Proves the baseline migration produces the schema the architecture assumes — and, more
 * importantly, that the append-only guard actually bites.
 *
 * <p>This is a miniature of mandatory test 7 (spec §17). When the ledger tables land in Phase 3
 * they get the same trigger and the same assertion.
 */
@DisplayName("baseline migration")
class BaselineMigrationIT extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("creates one schema per module")
    void createsModuleSchemas() {
        List<String> schemas = jdbc.queryForList(
                "SELECT schema_name FROM information_schema.schemata", String.class);

        assertThat(schemas).contains(
                "platform", "identity", "organization", "catalog", "supplier", "customer",
                "inventory", "accounting", "purchasing", "sales");
    }

    @Test
    @DisplayName("creates the platform tables")
    void createsPlatformTables() {
        List<String> tables = jdbc.queryForList(
                "SELECT table_name FROM information_schema.tables WHERE table_schema = 'platform'",
                String.class);

        assertThat(tables).containsExactlyInAnyOrder(
                "idempotency_key", "outbox", "audit_log", "document_sequence",
                "setting_value");   // V20, core plan 42: each organization's configured values
    }

    @Test
    @DisplayName("audit_log rejects UPDATE and DELETE")
    void auditLogIsAppendOnly() {
        UUID id = jdbc.queryForObject("""
                INSERT INTO platform.audit_log (action, entity_type)
                VALUES ('CREATE', 'Probe')
                RETURNING id
                """, UUID.class);

        assertThatThrownBy(() ->
                jdbc.update("UPDATE platform.audit_log SET action = 'TAMPER' WHERE id = ?", id))
                .hasMessageContaining("append-only");

        assertThatThrownBy(() ->
                jdbc.update("DELETE FROM platform.audit_log WHERE id = ?", id))
                .hasMessageContaining("append-only");

        Integer surviving = jdbc.queryForObject(
                "SELECT count(*) FROM platform.audit_log WHERE id = ?", Integer.class, id);
        assertThat(surviving).isEqualTo(1);
    }

    @Test
    @DisplayName("outbox stays mutable — the poller has to stamp it")
    void outboxIsNotAppendOnly() {
        UUID id = jdbc.queryForObject("""
                INSERT INTO platform.outbox (event_type, payload, occurred_at)
                VALUES ('Probe', '{}'::jsonb, now())
                RETURNING id
                """, UUID.class);

        int updated = jdbc.update(
                "UPDATE platform.outbox SET published_at = now() WHERE id = ?", id);

        assertThat(updated).isEqualTo(1);
    }

    @Test
    @DisplayName("database-assigned ids are UUIDv7 and time-ordered")
    void databaseAssignsTimeOrderedIds() {
        UUID first = jdbc.queryForObject(
                "INSERT INTO platform.audit_log (action, entity_type) "
                        + "VALUES ('PROBE', 'Order') RETURNING id", UUID.class);
        UUID second = jdbc.queryForObject(
                "INSERT INTO platform.audit_log (action, entity_type) "
                        + "VALUES ('PROBE', 'Order') RETURNING id", UUID.class);

        assertThat(first).isNotNull();
        assertThat(second).isNotNull();
        assertThat(first.version()).isEqualTo(7);
        assertThat(second.version()).isEqualTo(7);

        // v7 embeds a millisecond timestamp in the high 48 bits, so ids sort in creation order.
        // This is the property a random v4 key does not have, and the reason inserts append
        // to the index instead of scattering across it.
        assertThat(first.toString()).isLessThan(second.toString());
    }
}
