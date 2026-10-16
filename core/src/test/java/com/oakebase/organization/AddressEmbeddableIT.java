package com.oakebase.organization;

import com.oakebase.organization.internal.domain.Location;
import com.oakebase.organization.internal.persistence.LocationRepository;
import com.oakebase.shared.Address;
import com.oakebase.shared.Code;
import com.oakebase.shared.LifecycleStatus;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.UniqueCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Resolves audit finding C1: <em>can a Java record be used as a JPA {@code @Embeddable}?</em>
 *
 * <p>{@code Money}, {@code Quantity} and {@code Address} are all records. If Hibernate cannot
 * materialise one, all three value types need redesigning — and it is far cheaper to discover
 * that here, on a module that holds no money, than when {@code catalog} needs a price.
 *
 * <p>What is actually being proven: the record round-trips, it lands in six real columns rather
 * than a blob, its compact constructor still normalises values read back from the database, and
 * an all-null address does not become a phantom object.
 */
@DisplayName("Address as a JPA embeddable")
class AddressEmbeddableIT extends AbstractIntegrationTest {

    @Autowired
    private LocationRepository locations;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID organizationId;
    private UUID storeType;

    @BeforeEach
    void seedOrganization() {
        // Raw SQL on purpose: this test is about Address, not about the Organization aggregate.
        organizationId = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name)
                VALUES (?, 'Address Probe Co')
                RETURNING id
                """, UUID.class, UniqueCode.of("AP"));
        storeType = jdbc.queryForObject(
                "SELECT id FROM organization.location_type WHERE code = 'STORE' AND organization_id IS NULL", UUID.class);
    }

    /** A location of the system STORE type, carrying only what these tests are about: its address. */
    private Location aLocation(String code, String name, Address address) {
        return Location.create(organizationId, Code.of(code), name, null, storeType, null, Set.of(), address, null, null);
    }

    @Test
    @DisplayName("round-trips through the database unchanged")
    void roundTrips() {
        Address address = new Address(
                "12 Gulshan Avenue", "Level 4", "Dhaka", "Dhaka", "1212", "BD");

        Location saved = locations.saveAndFlush(aLocation("DHK", "Dhaka Location", address));

        Location loaded = locations.findById(saved.getId()).orElseThrow();

        assertThat(loaded.getAddress()).isEqualTo(address);
        assertThat(loaded.getAddress().line1()).isEqualTo("12 Gulshan Avenue");
        assertThat(loaded.getAddress().country()).isEqualTo("BD");
    }

    @Test
    @DisplayName("maps to six real columns, not a blob")
    void mapsToDiscreteColumns() {
        Location saved = locations.saveAndFlush(aLocation("CTG", "Chittagong Location",
                Address.of("Agrabad C/A", "Chittagong", "Chittagong", "4100")));

        // Queried column by column: if Hibernate had serialised the record, these would not exist.
        var row = jdbc.queryForMap("""
                SELECT address_line1, address_line2, address_city,
                       address_district, address_postal_code, address_country
                FROM organization.location WHERE id = ?
                """, saved.getId());

        assertThat(row.get("address_line1")).isEqualTo("Agrabad C/A");
        assertThat(row.get("address_line2")).isNull();
        assertThat(row.get("address_city")).isEqualTo("Chittagong");
        assertThat(row.get("address_district")).isEqualTo("Chittagong");
        assertThat(row.get("address_postal_code")).isEqualTo("4100");
        assertThat(row.get("address_country")).isEqualTo("BD");
    }

    @Test
    @DisplayName("the compact constructor normalises values read back from the database")
    void normalisesOnRead() {
        // Written behind the aggregate's back, deliberately un-normalised whitespace.
        //
        // Note what is NOT tested here: a lowercase country code. The location_country_valid CHECK
        // rejects one outright, so the database guarantees the invariant and Java never has to
        // repair it. Upper-casing is still done on construction and is covered by AddressTest,
        // which needs no container.
        UUID id = jdbc.queryForObject("""
                INSERT INTO organization.location
                    (organization_id, location_type_id, code, name, address_line1, address_city, address_country)
                VALUES (?, ?, 'SYL', 'Sylhet Location', '  99 Zindabazar  ', '   ', 'BD')
                RETURNING id
                """, UUID.class, organizationId, storeType);

        Location loaded = locations.findById(id).orElseThrow();

        assertThat(loaded.getAddress().line1()).isEqualTo("99 Zindabazar");  // trimmed
        assertThat(loaded.getAddress().city()).isNull();                    // blank became null
        assertThat(loaded.getAddress().country()).isEqualTo("BD");
    }

    @Test
    @DisplayName("the database refuses a country code that is not ISO alpha-2 uppercase")
    void countryCodeIsConstrained() {
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO organization.location (organization_id, location_type_id, code, name, address_country)
                VALUES (?, ?, 'BAD', 'Bad Country Location', 'bd')
                """, organizationId, storeType))
                .hasMessageContaining("location_country_valid");
    }

    @Test
    @DisplayName("an empty address stays empty and writes nulls")
    void emptyAddress() {
        Location saved = locations.saveAndFlush(aLocation("NUL", "No Address Location", Address.empty()));

        Location loaded = locations.findById(saved.getId()).orElseThrow();

        // Hibernate returns null for an all-null embeddable rather than an empty instance.
        // Callers must tolerate that, which is why the aggregate normalises null to Address.empty().
        assertThat(loaded.getAddress() == null || loaded.getAddress().isEmpty()).isTrue();

        Integer nonNullColumns = jdbc.queryForObject("""
                SELECT (address_line1 IS NOT NULL)::int + (address_city IS NOT NULL)::int
                FROM organization.location WHERE id = ?
                """, Integer.class, saved.getId());
        assertThat(nonNullColumns).isZero();
    }

    @Test
    @DisplayName("the aggregate persists its own invariants")
    void aggregateBasics() {
        Location saved = locations.saveAndFlush(aLocation("low", "Lowercase Code Location", null));

        assertThat(saved.getCode()).isEqualTo(Code.of("LOW"));            // normalised on the way in
        assertThat(saved.getStatus()).isEqualTo(LifecycleStatus.ACTIVE);
        assertThat(saved.getVersion()).isZero();
        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(saved.getId().version()).isEqualTo(7);        // UUIDv7 from Hibernate
    }
}
