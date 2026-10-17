package com.oakebase.inventory;

import com.oakebase.inventory.api.query.StockAvailabilityQuery;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import com.oakebase.support.UniqueCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Core plan 30: {@code availableAcrossBatches} for many products in one statement. Seeded with raw SQL, and held to the
 * one-product method of the same interface: for every kind of product the two must give the same number, or the demand view
 * and the order-confirmation check would disagree about what is on the shelf.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@DisplayName("StockAvailabilityQuery.availableAcrossBatches for many products")
class StockAvailabilityBatchIT extends AbstractIntegrationTest {

    private static final UUID NIL = new UUID(0L, 0L);

    @Autowired
    private StockAvailabilityQuery availability;
    @Autowired
    private JdbcTemplate jdbc;

    private UUID organization;
    private UUID location;
    private UUID otherLocation;
    private UUID uom;

    @BeforeEach
    void seed() {
        organization = TestIdentities.organization(jdbc, "AB");
        location = TestIdentities.locationOf(jdbc, "WAREHOUSE", organization, UniqueCode.of("W"), "Store", null, false);
        otherLocation = TestIdentities.locationOf(jdbc, "WAREHOUSE", organization, UniqueCode.of("X"), "Other", null, false);
        uom = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre') RETURNING id", UUID.class, UniqueCode.of("L"));
    }

    private UUID product(boolean tracked) {
        return jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id, is_batch_tracked, shelf_life_days)
                VALUES (?, ?, 'Milk', ?, ?, ?) RETURNING id
                """, UUID.class, organization, UniqueCode.of("P"), uom, tracked, tracked ? 7 : null);
    }

    private UUID batch(UUID product, String status) {
        return jdbc.queryForObject("""
                INSERT INTO inventory.batch (product_id, batch_no, expires_on, status) VALUES (?, ?, ?, ?) RETURNING id
                """, UUID.class, product, UniqueCode.of("B"), LocalDate.now().plusDays(30), status);
    }

    private void balance(UUID at, UUID product, UUID batch, String onHand, String reserved) {
        jdbc.update("""
                INSERT INTO inventory.stock_balance (location_id, product_id, batch_id, quantity_on_hand, quantity_reserved, avg_unit_cost)
                VALUES (?, ?, ?, ?::numeric, ?::numeric, 10)
                """, at, product, batch, onHand, reserved);
    }

    @Test
    @DisplayName("agrees with the one-product method for an untracked product, a tracked one with active/blocked/over-reserved batches, and a deficit")
    void agreesWithTheSingleProductMethod() {
        UUID untracked = product(false);
        balance(location, untracked, NIL, "100", "30");

        UUID tracked = product(true);
        balance(location, tracked, batch(tracked, "ACTIVE"), "50", "10");        // 40
        balance(location, tracked, batch(tracked, "ACTIVE"), "5", "20");         // over-reserved: counts 0, not -15
        balance(location, tracked, batch(tracked, "BLOCKED"), "40", "0");        // not issuable: counts 0
        balance(location, tracked, batch(tracked, "ACTIVE"), "12.5", "0");       // 12.5

        UUID deficit = product(false);
        balance(location, deficit, NIL, "10", "25");                              // -15: a recorded loss left it holding more than it has

        // A product whose batch-tracked flag changed after it was stocked keeps rows of the other kind; the catalog's flag
        // decides, as in the one-product method, and the leftovers are not counted.
        UUID flippedToTracked = product(true);
        balance(location, flippedToTracked, NIL, "80", "0");                      // stocked while untracked: ignored now
        balance(location, flippedToTracked, batch(flippedToTracked, "ACTIVE"), "6", "1");   // 5
        UUID flippedToUntracked = product(false);
        balance(location, flippedToUntracked, NIL, "9", "0");                     // 9
        balance(location, flippedToUntracked, batch(flippedToUntracked, "ACTIVE"), "70", "0");  // stocked while tracked: ignored now

        UUID absent = product(false);                                             // no balance row at this location
        UUID elsewhere = product(false);
        balance(otherLocation, elsewhere, NIL, "999", "0");                       // stock at another place does not count here

        Map<UUID, BigDecimal> many = availability.availableAcrossBatches(location,
                List.of(untracked, tracked, deficit, flippedToTracked, flippedToUntracked, absent, elsewhere));

        assertThat(many.get(untracked)).isEqualByComparingTo("70");
        assertThat(many.get(tracked)).isEqualByComparingTo("52.5");
        assertThat(many.get(deficit)).isEqualByComparingTo("-15");
        assertThat(many.get(flippedToTracked)).isEqualByComparingTo("5");
        assertThat(many.get(flippedToUntracked)).isEqualByComparingTo("9");
        assertThat(many).doesNotContainKeys(absent, elsewhere);
        for (UUID product : List.of(untracked, tracked, deficit, flippedToTracked, flippedToUntracked)) {
            assertThat(many.get(product)).as("same as the one-product method").isEqualByComparingTo(availability.availableAcrossBatches(location, product));
        }
        assertThat(availability.availableAcrossBatches(location, absent)).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("many products at once, and nothing for an empty collection")
    void manyProductsAndNone() {
        List<UUID> many = new java.util.ArrayList<>();
        for (int i = 0; i < 20; i++) {
            UUID p = product(false);
            balance(location, p, NIL, "10", "0");
            many.add(p);
        }
        // The method is a single SQL statement by construction (one GROUP BY over the balance rows); the statement counter
        // only sees Hibernate's statements, so this checks the answer, not the count.
        assertThat(availability.availableAcrossBatches(location, many)).hasSize(20)
                .allSatisfy((product, quantity) -> assertThat(quantity).isEqualByComparingTo("10"));
        assertThat(availability.availableAcrossBatches(location, List.of())).isEmpty();
    }
}
