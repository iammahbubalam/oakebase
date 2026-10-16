package com.oakebase.organization;

import com.oakebase.organization.api.query.OrganizationQuery;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.UniqueCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.ZoneId;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The contract other modules depend on, exercised the way they will use it: through the interfaces
 * in {@code organization.api.query}, never through the services.
 *
 * <p>Written because these methods had no coverage at all. {@code OrganizationApiIT} drives the
 * HTTP surface, which happens to leave the published surface — the part {@code inventory},
 * {@code sales} and {@code accounting} will actually call — completely untested. A change to any
 * of them would have broken those modules with a green build.
 *
 * <p>Data is inserted with raw SQL rather than through the services, so a bug in a service cannot
 * make a query test pass by agreeing with it.
 */
@DisplayName("organization published API")
class PublishedApiIT extends AbstractIntegrationTest {

    @Autowired
    private OrganizationQuery organizations;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID activeOrg;
    private UUID archivedOrg;

    private static String unique(String prefix) {
        return UniqueCode.of(prefix);
    }

    @BeforeEach
    void seed() {
        activeOrg = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name, timezone)
                VALUES (?, 'Active Co', 'Asia/Dhaka') RETURNING id
                """, UUID.class, unique("AO"));

        archivedOrg = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name, status)
                VALUES (?, 'Archived Co', 'ARCHIVED') RETURNING id
                """, UUID.class, unique("XO"));
    }

    @Test
    @DisplayName("activeOrganizationIds lists the live organizations and leaves out the archived")
    void activeOrganizationIds() {
        assertThat(organizations.activeOrganizationIds()).contains(activeOrg).doesNotContain(archivedOrg);
    }

    @Test
    @DisplayName("existsAndActive is true only for a live organization")
    void existsAndActive() {
        assertThat(organizations.existsAndActive(activeOrg)).isTrue();
        assertThat(organizations.existsAndActive(archivedOrg)).isFalse();
        assertThat(organizations.existsAndActive(UUID.randomUUID())).isFalse();
    }

    @Test
    @DisplayName("timezoneOf returns the business zone, not UTC")
    void timezoneOf() {
        // Accounting uses this to decide which fiscal period a timestamp falls in. Returning UTC
        // here would put every late-evening transaction in Dhaka into the following day.
        assertThat(organizations.timezoneOf(activeOrg)).isEqualTo(ZoneId.of("Asia/Dhaka"));
    }

    @Test
    @DisplayName("findById returns a view, never an entity")
    void findByIdReturnsViews() {
        assertThat(organizations.findById(activeOrg)).isPresent();
        assertThat(organizations.findById(UUID.randomUUID())).isEmpty();
    }
}
