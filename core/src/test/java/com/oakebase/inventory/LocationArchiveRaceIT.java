package com.oakebase.inventory;

import com.oakebase.organization.api.query.LocationQuery;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import com.oakebase.support.UniqueCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Found by the plan-25 module audit: an archive that counts "any stock here?" while a receipt is still
 * uncommitted would archive a location that then holds stock - which can no longer be issued from, billed or
 * received. The archive takes the location row exclusively before it counts, and every command that makes the
 * location "in use" holds it shared, so whichever comes second sees what the first committed.
 *
 * <p>Repeated, because a race that passes once proves little. The invariant is asserted whichever side wins:
 * <em>never an archived location holding stock</em>.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("archiving a location while stock arrives")
class LocationArchiveRaceIT extends AbstractIntegrationTest {

    private static final int ROUNDS = 15;

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private LocationQuery locationQuery;
    @Autowired
    private PlatformTransactionManager txManager;

    @Test
    @DisplayName("deterministic: a stock arrival that has not committed yet is waited for by the archive, which then refuses")
    void archiveWaitsForAnUncommittedArrival() throws Exception {
        UUID organization = TestIdentities.organization(jdbc, "ARD");
        String bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
        UUID uom = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre') RETURNING id",
                UUID.class, UniqueCode.of("L"));
        UUID product = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, 'Milk', ?) RETURNING id
                """, UUID.class, organization, UniqueCode.of("MILK"), uom);
        UUID place = TestIdentities.location(jdbc, organization, "R", null, null, "STORE", "HOLD_STOCK");

        CountDownLatch held = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(1);
        try {
            // The arrival: holds the location, writes the stock, and only commits after the archive has had time to start.
            Future<?> arrival = pool.submit(() -> new TransactionTemplate(txManager).executeWithoutResult(status -> {
                assertThat(locationQuery.holdActive(place)).isTrue();
                jdbc.update("INSERT INTO inventory.stock_balance (location_id, product_id, quantity_on_hand, avg_unit_cost) "
                        + "VALUES (?, ?, 5, 10)", place, product);
                held.countDown();
                try {
                    Thread.sleep(1500);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));
            held.await();
            var archive = mvc.perform(post("/api/v1/locations/" + place + "/archive")
                    .header(HttpHeaders.AUTHORIZATION, bearer)).andReturn().getResponse();
            arrival.get();

            assertThat(archive.getStatus()).as(archive.getContentAsString()).isEqualTo(409);
            assertThat(archive.getContentAsString()).contains("LOCATION.IN_USE");
            assertThat(jdbc.queryForObject("SELECT status FROM organization.location WHERE id = ?", String.class, place))
                    .isEqualTo("ACTIVE");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("an archive and a receipt racing at one location: never an archived location with stock on hand")
    void neverArchivedWithStock() throws Exception {
        UUID organization = TestIdentities.organization(jdbc, "ARC");
        String bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
        UUID uom = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre') RETURNING id",
                UUID.class, UniqueCode.of("L"));
        UUID product = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, 'Milk', ?) RETURNING id
                """, UUID.class, organization, UniqueCode.of("MILK"), uom);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        int archivedFirst = 0;
        int receivedFirst = 0;
        try {
            for (int round = 1; round <= ROUNDS; round++) {
                UUID place = TestIdentities.location(jdbc, organization, "R", null, null, "STORE", "HOLD_STOCK");
                CountDownLatch go = new CountDownLatch(1);
                List<Future<Integer>> results = new ArrayList<>();
                for (Callable<Integer> command : List.<Callable<Integer>>of(
                        () -> {
                            go.await();
                            return mvc.perform(post("/api/v1/locations/" + place + "/archive")
                                    .header(HttpHeaders.AUTHORIZATION, bearer)).andReturn().getResponse().getStatus();
                        },
                        () -> {
                            go.await();
                            return mvc.perform(post("/api/v1/inventory/adjustments")
                                    .header(HttpHeaders.AUTHORIZATION, bearer)
                                    .header("Idempotency-Key", UUID.randomUUID().toString())
                                    .contentType(MediaType.APPLICATION_JSON).content("""
                                            {"locationId":"%s","productId":"%s","quantity":5,"unitCost":10,
                                             "reasonCode":"OPENING_BALANCE"}""".formatted(place, product)))
                                    .andReturn().getResponse().getStatus();
                        })) {
                    results.add(pool.submit(command));
                }
                go.countDown();
                int archive = results.get(0).get();
                int receipt = results.get(1).get();

                String status = jdbc.queryForObject("SELECT status FROM organization.location WHERE id = ?",
                        String.class, place);
                BigDecimal onHand = jdbc.queryForObject("""
                        SELECT coalesce(sum(quantity_on_hand), 0) FROM inventory.stock_balance WHERE location_id = ?
                        """, BigDecimal.class, place);
                assertThat("ARCHIVED".equals(status) && onHand.signum() != 0)
                        .as("round %d: archive=%d receipt=%d status=%s onHand=%s", round, archive, receipt, status, onHand)
                        .isFalse();
                // The two outcomes that are allowed: the receipt landed and the archive was refused, or the
                // archive won and the receipt was refused (the location was already archived).
                assertThat(archive == 200 ^ receipt == 201)
                        .as("round %d: exactly one of archive/receipt wins (%d/%d)", round, archive, receipt).isTrue();
                if (archive == 200) {
                    archivedFirst++;
                } else {
                    receivedFirst++;
                }
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(archivedFirst + receivedFirst).isEqualTo(ROUNDS);
    }
}
