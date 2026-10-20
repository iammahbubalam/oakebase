package com.oakebase.platform.internal.settings;

import com.oakebase.platform.api.security.ScopeRef;
import com.oakebase.platform.api.security.ScopeType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Reads and writes {@code platform.setting_value} (core plan 42). Raw SQL, like the rest of {@code platform}: a
 * key-value row has no behaviour for an aggregate to hold, and the version protocol is one {@code WHERE version = ?}.
 *
 * <p>Every <em>read</em>, and every insert, names the organization; there is no query that reads a setting without one.
 * An update or delete addresses a row by its id and the version the caller saw - ids are unique, and the row was
 * found through an organization-scoped read a moment earlier in the same transaction.
 *
 * <p><strong>Versions come from one sequence.</strong> Every write takes the next number, so no version is ever
 * reused: a quote taken before a revert-and-save cannot match the new value and overwrite it.
 */
@Component
public class SettingValueStore {

    /** One configured value. {@code value} is the parsed JSON ({@code Boolean}, {@code Number}, {@code String}, {@code List}). */
    public record Row(UUID id, UUID organizationId, String key, ScopeRef scope, Object value, long version,
                      Instant updatedAt, UUID updatedBy) {
    }

    private static final String COLUMNS = "id, organization_id, setting_key, scope_type, scope_id, value::text AS value_json,"
            + " version, updated_at, updated_by";

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    SettingValueStore(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /**
     * The configured values of one setting at exactly these places of one organization - what resolution walks. Narrowed
     * to the places of the chain, so the cost does not grow with the number of branches that configured something.
     */
    public List<Row> forKeyAt(UUID organizationId, String key, List<ScopeRef> places) {
        List<Object> args = new ArrayList<>(List.of(organizationId, key));
        places.forEach(place -> args.add(place.id()));
        return jdbc.query("SELECT " + COLUMNS + " FROM platform.setting_value WHERE organization_id = ? AND setting_key = ?"
                        + " AND scope_id IN (" + placeholders(places.size()) + ")",
                (rs, n) -> map(rs), args.toArray()).stream().filter(row -> places.contains(row.scope())).toList();
    }

    /** Every configured value, of every setting, at exactly these places of one organization. */
    public List<Row> forPlaces(UUID organizationId, List<ScopeRef> places) {
        List<Object> args = new ArrayList<>(List.of(organizationId));
        places.forEach(place -> args.add(place.id()));
        return jdbc.query("SELECT " + COLUMNS + " FROM platform.setting_value WHERE organization_id = ?"
                        + " AND scope_id IN (" + placeholders(places.size()) + ") ORDER BY setting_key",
                (rs, n) -> map(rs), args.toArray()).stream().filter(row -> places.contains(row.scope())).toList();
    }

    private static String placeholders(int count) {
        return String.join(", ", Collections.nCopies(count, "?"));
    }

    public Optional<Row> find(UUID organizationId, String key, ScopeRef scope) {
        return jdbc.query("SELECT " + COLUMNS + " FROM platform.setting_value WHERE organization_id = ? AND setting_key = ?"
                        + " AND scope_type = ? AND scope_id = ?",
                (rs, n) -> map(rs), organizationId, key, scope.type().name(), scope.id()).stream().findFirst();
    }

    /** @return false when a row for that place already exists (a concurrent first save won) */
    public boolean insert(UUID organizationId, String key, ScopeRef scope, Object value, UUID actor) {
        return jdbc.update("INSERT INTO platform.setting_value (organization_id, setting_key, scope_type, scope_id, value,"
                        + " created_by, updated_by) VALUES (?, ?, ?, ?, ?::jsonb, ?, ?)"
                        + " ON CONFLICT (organization_id, setting_key, scope_type, scope_id) DO NOTHING",
                organizationId, key, scope.type().name(), scope.id(), json.writeValueAsString(value), actor, actor) == 1;
    }

    /** @return false when the row is no longer at {@code expectedVersion} */
    public boolean update(UUID id, Object value, long expectedVersion, UUID actor) {
        return jdbc.update("UPDATE platform.setting_value SET value = ?::jsonb, version = nextval('platform.setting_version_seq'), updated_at = now(),"
                        + " updated_by = ? WHERE id = ? AND version = ?",
                json.writeValueAsString(value), actor, id, expectedVersion) == 1;
    }

    /** @return false when the row is no longer at {@code expectedVersion} */
    public boolean delete(UUID id, long expectedVersion) {
        return jdbc.update("DELETE FROM platform.setting_value WHERE id = ? AND version = ?", id, expectedVersion) == 1;
    }

    private Row map(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Row(rs.getObject("id", UUID.class), rs.getObject("organization_id", UUID.class),
                rs.getString("setting_key"),
                new ScopeRef(ScopeType.valueOf(rs.getString("scope_type")), rs.getObject("scope_id", UUID.class)),
                json.readValue(rs.getString("value_json"), Object.class), rs.getLong("version"),
                rs.getTimestamp("updated_at").toInstant(), rs.getObject("updated_by", UUID.class));
    }
}
