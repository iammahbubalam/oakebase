package com.oakebase.sales;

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
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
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
 * Core plan 28, test 4's family: a count posted at the same moment as sales and adjustments on the same stock. The
 * variance is measured against the book quantity as of the count, so whatever order the others land in, the count's own
 * effect is exactly what was counted minus what the books held then - and two posts of one count book it once.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("a stock count racing sales")
class StockCountConcurrencyIT extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;

    @Test
    @DisplayName("two posts of one count, plus sales and adjustments: booked once, no deadlock, never negative, books balanced")
    void raceKeepsTheBooks() throws Exception {
        String bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
        UUID org = TestIdentities.organization(jdbc, "SCC");
        TestIdentities.withBooks(jdbc, org);
        for (String[] account : new String[][] {{"5000", "COGS", "EXPENSE", "DEBIT", "COGS"},
                {"1100", "Receivable", "ASSET", "DEBIT", "AR_CONTROL"}, {"4000", "Revenue", "INCOME", "CREDIT", "SALES_REVENUE"},
                {"1010", "Cash", "ASSET", "DEBIT", "CASH"}}) {
            jdbc.update("INSERT INTO accounting.account (organization_id, code, name, account_type, normal_balance, role) "
                    + "VALUES (?, ?, ?, ?, ?, ?)", org, account[0], account[1], account[2], account[3], account[4]);
        }
        UUID shop = TestIdentities.location(jdbc, org, "SH", null, null, "STORE", "HOLD_STOCK", "SELL", "RECEIVE");
        UUID uom = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre') RETURNING id", UUID.class, UniqueCode.of("L"));
        UUID product = jdbc.queryForObject("INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, 'Milk', ?) RETURNING id",
                UUID.class, org, UniqueCode.of("MILK"), uom);
        UUID customer = jdbc.queryForObject("INSERT INTO customer.customer (organization_id, code, name) VALUES (?, ?, 'Shop') RETURNING id",
                UUID.class, org, UniqueCode.of("CUST"));
        Instant threeDaysAgo = Instant.now().minus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        assertThat(call(bearer, "/api/v1/inventory/adjustments", """
                {"locationId":"%s","productId":"%s","quantity":500,"unitCost":50,"reasonCode":"OPENING_BALANCE","occurredAt":"%s"}"""
                .formatted(shop, product, threeDaysAgo)).status()).isEqualTo(201);

        // The shelf was looked at yesterday and held 495 where the books say 500.
        Instant countedAt = Instant.now().minus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        Reply opened = call(bearer, "/api/v1/stock-counts", """
                {"locationId":"%s","countedAt":"%s","lines":[{"productId":"%s","countedQuantity":495}]}"""
                .formatted(shop, countedAt, product));
        assertThat(opened.status()).isEqualTo(201);
        String countId = json.readTree(opened.body()).get("id").stringValue();

        // Fewer threads than pooled connections: a request that holds a connection while waiting on a row lock and then needs
        // a second one (audit, idempotency) would otherwise starve the pool - an artifact of the test, not of the posting.
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Reply>> results = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                int kind = i % 4;
                Callable<Reply> task = () -> {
                    go.await();
                    return switch (kind) {
                        case 0 -> call(bearer, "/api/v1/stock-counts/" + countId + "/post", null);
                        case 1 -> call(bearer, "/api/v1/sales-orders/quick-sale", """
                                {"organizationId":"%s","locationId":"%s","customerId":"%s","occurredAt":"%s",
                                 "lines":[{"productId":"%s","uomId":"%s","quantity":1,"unitPrice":75}]}"""
                                .formatted(org, shop, customer, Instant.now().minusSeconds(30), product, uom));
                        case 2 -> call(bearer, "/api/v1/inventory/adjustments", """
                                {"locationId":"%s","productId":"%s","quantity":-1,"unitCost":0,"reasonCode":"WASTAGE","occurredAt":"%s"}"""
                                .formatted(shop, product, Instant.now().minusSeconds(30)));
                        default -> call(bearer, "/api/v1/inventory/adjustments", """
                                {"locationId":"%s","productId":"%s","quantity":2,"unitCost":51,"reasonCode":"RECOUNT","occurredAt":"%s"}"""
                                .formatted(shop, product, Instant.now().minusSeconds(30)));
                    };
                };
                results.add(pool.submit(task));
            }
            go.countDown();
            int posted = 0;
            int sold = 0;
            int wasted = 0;
            int found = 0;
            for (int i = 0; i < results.size(); i++) {
                int status = results.get(i).get().status();
                assertThat(status).as("call %d: no deadlock, no server error", i).isLessThan(500);
                if (status < 300) {
                    switch (i % 4) {
                        case 0 -> posted++;
                        case 1 -> sold++;
                        case 2 -> wasted++;
                        default -> found++;
                    }
                }
            }
            assertThat(posted).as("two threads posted the same count; exactly one booked it").isEqualTo(1);
            // Whatever order they landed in: 500 opening, -5 from the count (495 counted vs 500 as of yesterday),
            // minus what sold and was wasted, plus what was found.
            assertThat(jdbc.queryForObject("SELECT quantity_on_hand FROM inventory.stock_balance WHERE location_id = ? AND product_id = ?",
                    BigDecimal.class, shop, product)).isEqualByComparingTo(String.valueOf(500 - 5 - sold - wasted + 2 * found));
        } finally {
            pool.shutdownNow();
        }

        assertThat(jdbc.queryForObject("SELECT count(*) FROM inventory.stock_movement WHERE source_doc_id = ?::uuid", Integer.class, countId))
                .as("the count wrote its one adjustment once").isEqualTo(1);
        BigDecimal ledgerValue = jdbc.queryForObject("""
                SELECT coalesce(sum(m.total_cost), 0) FROM inventory.stock_movement m
                JOIN organization.location l ON l.id = m.location_id WHERE l.organization_id = ?""", BigDecimal.class, org);
        BigDecimal inventoryAccount = jdbc.queryForObject("""
                SELECT coalesce(sum(jl.debit - jl.credit), 0) FROM accounting.journal_line jl
                JOIN accounting.account a ON a.id = jl.account_id WHERE a.organization_id = ? AND a.role = 'INVENTORY'""", BigDecimal.class, org);
        assertThat(inventoryAccount).as("the tenth test, under contention").isEqualByComparingTo(ledgerValue);
        assertThat(jdbc.queryForObject("""
                SELECT coalesce(sum(jl.debit - jl.credit), 0) FROM accounting.journal_line jl
                JOIN accounting.journal_entry e ON e.id = jl.journal_entry_id WHERE e.organization_id = ?""", BigDecimal.class, org))
                .as("trial balance").isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("a three-product count racing sales that list the same products in the opposite order: no deadlock, books balanced")
    void opposingLineOrdersDoNotDeadlock() throws Exception {
        String bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
        UUID org = TestIdentities.organization(jdbc, "SCD");
        TestIdentities.withBooks(jdbc, org);
        for (String[] account : new String[][] {{"5000", "COGS", "EXPENSE", "DEBIT", "COGS"},
                {"1100", "Receivable", "ASSET", "DEBIT", "AR_CONTROL"}, {"4000", "Revenue", "INCOME", "CREDIT", "SALES_REVENUE"},
                {"1010", "Cash", "ASSET", "DEBIT", "CASH"}}) {
            jdbc.update("INSERT INTO accounting.account (organization_id, code, name, account_type, normal_balance, role) "
                    + "VALUES (?, ?, ?, ?, ?, ?)", org, account[0], account[1], account[2], account[3], account[4]);
        }
        UUID shop = TestIdentities.location(jdbc, org, "SH", null, null, "STORE", "HOLD_STOCK", "SELL", "RECEIVE");
        UUID uom = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre') RETURNING id", UUID.class, UniqueCode.of("L"));
        UUID customer = jdbc.queryForObject("INSERT INTO customer.customer (organization_id, code, name) VALUES (?, ?, 'Shop') RETURNING id",
                UUID.class, org, UniqueCode.of("CUST"));
        List<UUID> products = new ArrayList<>();
        for (String code : List.of("A", "B", "C")) {
            products.add(jdbc.queryForObject("INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, ?, ?) RETURNING id",
                    UUID.class, org, UniqueCode.of(code), code, uom));
        }
        products.sort(java.util.Comparator.naturalOrder());     // the count locks ascending...
        List<UUID> descending = new ArrayList<>(products);
        java.util.Collections.reverse(descending);               // ...the sales name them descending
        Instant threeDaysAgo = Instant.now().minus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        for (UUID product : products) {
            assertThat(call(bearer, "/api/v1/inventory/adjustments", """
                    {"locationId":"%s","productId":"%s","quantity":100,"unitCost":10,"reasonCode":"OPENING_BALANCE","occurredAt":"%s"}"""
                    .formatted(shop, product, threeDaysAgo)).status()).isEqualTo(201);
        }
        String countedAt = Instant.now().minus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS).toString();
        String sheet = String.join(",", products.stream().map(p -> "{\"productId\":\"" + p + "\",\"countedQuantity\":97}").toList());
        Reply opened = call(bearer, "/api/v1/stock-counts",
                "{\"locationId\":\"" + shop + "\",\"countedAt\":\"" + countedAt + "\",\"lines\":[" + sheet + "]}");
        String countId = json.readTree(opened.body()).get("id").stringValue();
        String saleLines = String.join(",", descending.stream()
                .map(p -> "{\"productId\":\"" + p + "\",\"uomId\":\"" + uom + "\",\"quantity\":1,\"unitPrice\":20}").toList());

        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Reply>> results = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                int kind = i % 4;
                results.add(pool.submit(() -> {
                    go.await();
                    return kind == 0 ? call(bearer, "/api/v1/stock-counts/" + countId + "/post", null)
                            : call(bearer, "/api/v1/sales-orders/quick-sale", """
                                    {"organizationId":"%s","locationId":"%s","customerId":"%s","occurredAt":"%s","lines":[%s]}"""
                                    .formatted(org, shop, customer, Instant.now().minusSeconds(30), saleLines));
                }));
            }
            go.countDown();
            int posted = 0;
            int sold = 0;
            for (int i = 0; i < results.size(); i++) {
                int status = results.get(i).get().status();
                assertThat(status).as("call %d: no deadlock, no server error", i).isLessThan(500);
                if (status < 300) {
                    if (i % 4 == 0) {
                        posted++;
                    } else {
                        sold++;
                    }
                }
            }
            assertThat(posted).as("the count is booked once").isEqualTo(1);
            assertThat(sold).as("every sale fits the stock, so every sale goes through").isEqualTo(6);
            for (UUID product : products) {
                assertThat(jdbc.queryForObject("SELECT quantity_on_hand FROM inventory.stock_balance WHERE location_id = ? AND product_id = ?",
                        BigDecimal.class, shop, product)).as("100 - 3 from the count - %d sold".formatted(sold))
                        .isEqualByComparingTo(String.valueOf(100 - 3 - sold));
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.queryForObject("""
                SELECT coalesce(sum(jl.debit - jl.credit), 0) FROM accounting.journal_line jl
                JOIN accounting.journal_entry e ON e.id = jl.journal_entry_id WHERE e.organization_id = ?""", BigDecimal.class, org))
                .as("trial balance").isEqualByComparingTo("0");
    }

    private record Reply(int status, String body) {
    }

    private Reply call(String bearer, String path, String body) throws Exception {
        var request = post(path).header(HttpHeaders.AUTHORIZATION, bearer).header("Idempotency-Key", UUID.randomUUID().toString());
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        var response = mvc.perform(request).andReturn().getResponse();
        return new Reply(response.getStatus(), response.getContentAsString());
    }
}
