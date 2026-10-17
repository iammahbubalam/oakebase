package com.oakebase.customer;

import com.oakebase.customer.api.query.CustomerQuery;
import com.oakebase.customer.api.view.DeliveryPointView;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.StatementCount;
import com.oakebase.support.TestIdentities;
import com.oakebase.support.UniqueCode;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Core plan 31, the published query {@code sales} asks for the delivery man's screen: which address of a customer is the
 * place to deliver to. Seeded with raw SQL (explicit creation times, so "the oldest wins" is under the test's control), and
 * read through {@link CustomerQuery} the way another module reads it.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@DisplayName("CustomerQuery.deliveryPointsOf")
class CustomerDeliveryPointIT extends AbstractIntegrationTest {

    @Autowired
    private CustomerQuery customers;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private UUID organization;

    @BeforeEach
    void seed() {
        organization = TestIdentities.organization(jdbc, "DPQ");
    }

    private UUID customer() {
        return jdbc.queryForObject("INSERT INTO customer.customer (organization_id, code, name) VALUES (?, ?, 'Shop') RETURNING id",
                UUID.class, organization, UniqueCode.of("DP"));
    }

    /** An address created {@code minutesAgo} minutes ago; {@code latitude} null means no point. */
    private void address(UUID customer, String type, boolean isDefault, String latitude, int minutesAgo) {
        jdbc.update("""
                INSERT INTO customer.customer_address
                    (customer_id, address_type, is_default, latitude, longitude, point_source, point_set_at, created_at)
                VALUES (?, ?, ?, ?::numeric, ?::numeric, ?, ?, now() - make_interval(mins => ?))
                """, customer, type, isDefault, latitude, latitude == null ? null : "90.5000",
                latitude == null ? null : "MANUAL", latitude == null ? null : java.sql.Timestamp.from(java.time.Instant.now()),
                minutesAgo);
    }

    private DeliveryPointView pointOf(UUID customer) {
        return customers.deliveryPointsOf(List.of(customer)).get(customer);
    }

    @Test
    @DisplayName("ranks: default shipping, then any default, then a shipping address, then any address - only addresses with a point compete")
    void rankOrder() {
        UUID c = customer();
        address(c, "BILLING", false, "20.0", 50);
        assertThat(pointOf(c).latitude()).as("any address with a point").isEqualByComparingTo("20.0");

        address(c, "SHIPPING", false, "21.0", 40);
        assertThat(pointOf(c).latitude()).as("a shipping address beats any other").isEqualByComparingTo("21.0");

        address(c, "BILLING", true, "22.0", 30);
        assertThat(pointOf(c).latitude()).as("a default address beats a non-default shipping one").isEqualByComparingTo("22.0");

        address(c, "SHIPPING", true, "23.0", 20);
        assertThat(pointOf(c).latitude()).as("the default shipping address beats everything").isEqualByComparingTo("23.0");
    }

    @Test
    @DisplayName("within a rank the oldest wins, so the answer does not move when an unrelated address is added")
    void oldestWinsWithinARank() {
        UUID c = customer();
        address(c, "SHIPPING", true, "30.0", 10);
        address(c, "SHIPPING", true, "31.0", 90);
        address(c, "SHIPPING", true, "32.0", 50);
        assertThat(pointOf(c).latitude()).isEqualByComparingTo("31.0");

        address(c, "OTHER", false, "33.0", 1);
        assertThat(pointOf(c).latitude()).isEqualByComparingTo("31.0");
    }

    @Test
    @DisplayName("an address without a point never wins, even the default shipping one; a customer with no point anywhere is absent")
    void addressesWithoutAPointAreIgnored() {
        UUID mapped = customer();
        address(mapped, "SHIPPING", true, null, 60);
        address(mapped, "BILLING", false, "40.0", 10);
        assertThat(pointOf(mapped).latitude()).isEqualByComparingTo("40.0");

        UUID unmapped = customer();
        address(unmapped, "SHIPPING", true, null, 5);
        UUID noAddress = customer();

        Map<UUID, DeliveryPointView> found = customers.deliveryPointsOf(List.of(mapped, unmapped, noAddress, UUID.randomUUID()));
        assertThat(found).containsOnlyKeys(mapped);
    }

    @Test
    @DisplayName("one statement however many customers; an empty collection asks the database nothing")
    void oneQueryForAPage() {
        List<UUID> many = new java.util.ArrayList<>();
        for (int i = 0; i < 25; i++) {
            UUID c = customer();
            address(c, "SHIPPING", true, "41.0", 5);
            many.add(c);
        }
        var counted = StatementCount.of(entityManagerFactory, () -> customers.deliveryPointsOf(many));
        assertThat(counted.result()).hasSize(25);
        assertThat(counted.statements()).isEqualTo(1);

        var none = StatementCount.of(entityManagerFactory, () -> customers.deliveryPointsOf(List.of()));
        assertThat(none.result()).isEmpty();
        assertThat(none.statements()).isZero();
    }
}
