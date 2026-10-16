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
 * Core plan 26, the lock-order check: a stock adjustment now takes the stock row, then the fiscal-period row, then the
 * journal sequence - the order quick sales and deliveries already use. Many of both at the same stock at the same moment
 * must not deadlock (no 5xx), and afterwards the books still balance and equal the stock ledger (tests 3, 4 and the tenth).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("stock adjustments racing sales")
class StockPostingConcurrencyIT extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("adjustments up and down racing quick sales on one product at one shop: no deadlock, books balanced, GL == stock ledger")
    void noDeadlockAndTheBooksBalance() throws Exception {
        String bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
        UUID org = TestIdentities.organization(jdbc, "SPC");
        TestIdentities.withBooks(jdbc, org);
        for (String[] account : new String[][] {{"5000", "COGS", "EXPENSE", "DEBIT", "COGS"},
                {"1100", "Receivable", "ASSET", "DEBIT", "AR_CONTROL"}, {"4000", "Revenue", "INCOME", "CREDIT", "SALES_REVENUE"},
                {"1010", "Cash", "ASSET", "DEBIT", "CASH"}}) {
            jdbc.update("INSERT INTO accounting.account (organization_id, code, name, account_type, normal_balance, role) "
                    + "VALUES (?, ?, ?, ?, ?, ?)", org, account[0], account[1], account[2], account[3], account[4]);
        }
        UUID shop = TestIdentities.location(jdbc, org, "SH", null, null, "STORE", "HOLD_STOCK", "SELL", "RECEIVE");
        UUID uom = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre') RETURNING id",
                UUID.class, UniqueCode.of("L"));
        UUID product = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, 'Milk', ?) RETURNING id
                """, UUID.class, org, UniqueCode.of("MILK"), uom);
        UUID customer = jdbc.queryForObject("""
                INSERT INTO customer.customer (organization_id, code, name) VALUES (?, ?, 'Shop') RETURNING id
                """, UUID.class, org, UniqueCode.of("CUST"));
        // Opening stock through the front door, so the ledger and the books start equal.
        assertThat(call(bearer, "/api/v1/inventory/adjustments", """
                {"locationId":"%s","productId":"%s","quantity":500,"unitCost":50,"reasonCode":"OPENING_BALANCE"}"""
                .formatted(shop, product))).isEqualTo(201);

        int threads = 24;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                int kind = i % 3;
                Callable<Integer> task = () -> {
                    go.await();
                    return switch (kind) {
                        case 0 -> call(bearer, "/api/v1/sales-orders/quick-sale", """
                                {"organizationId":"%s","locationId":"%s","customerId":"%s","occurredAt":"2026-09-22T14:00:00Z",
                                 "lines":[{"productId":"%s","uomId":"%s","quantity":1,"unitPrice":75}]}"""
                                .formatted(org, shop, customer, product, uom));
                        case 1 -> call(bearer, "/api/v1/inventory/adjustments", """
                                {"locationId":"%s","productId":"%s","quantity":-1,"unitCost":0,"reasonCode":"WASTAGE"}"""
                                .formatted(shop, product));
                        default -> call(bearer, "/api/v1/inventory/adjustments", """
                                {"locationId":"%s","productId":"%s","quantity":2,"unitCost":51,"reasonCode":"RECOUNT"}"""
                                .formatted(shop, product));
                    };
                };
                results.add(pool.submit(task));
            }
            go.countDown();
            int sold = 0;
            int adjusted = 0;
            for (int i = 0; i < results.size(); i++) {
                int status = results.get(i).get();
                assertThat(status).as("call %d: no deadlock, no server error", i).isLessThan(500);
                if (status == 201) {
                    if (i % 3 == 0) {
                        sold++;
                    } else {
                        adjusted++;
                    }
                }
            }
            // The race must really have been sales against adjustments: all of them fit the stock, so all must succeed.
            assertThat(sold).as("quick sales that went through").isEqualTo(8);
            assertThat(adjusted).as("adjustments that went through").isEqualTo(16);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM accounting.journal_entry WHERE organization_id = ? "
                    + "AND source_doc_type = 'STOCK_ADJUSTMENT'", Integer.class, org))
                    .as("one entry per adjustment (the opening balance is its own type)").isEqualTo(adjusted);
        } finally {
            pool.shutdownNow();
        }

        BigDecimal ledgerValue = jdbc.queryForObject("""
                SELECT coalesce(sum(m.total_cost), 0) FROM inventory.stock_movement m
                JOIN organization.location l ON l.id = m.location_id WHERE l.organization_id = ?""", BigDecimal.class, org);
        BigDecimal inventoryAccount = jdbc.queryForObject("""
                SELECT coalesce(sum(jl.debit - jl.credit), 0) FROM accounting.journal_line jl
                JOIN accounting.account a ON a.id = jl.account_id WHERE a.organization_id = ? AND a.role = 'INVENTORY'""",
                BigDecimal.class, org);
        assertThat(inventoryAccount).isEqualByComparingTo(ledgerValue);
        assertThat(jdbc.queryForObject("""
                SELECT coalesce(sum(jl.debit - jl.credit), 0) FROM accounting.journal_line jl
                JOIN accounting.journal_entry e ON e.id = jl.journal_entry_id WHERE e.organization_id = ?""",
                BigDecimal.class, org)).as("trial balance").isEqualByComparingTo("0");
        assertThat(jdbc.queryForObject("SELECT quantity_on_hand >= 0 FROM inventory.stock_balance WHERE location_id = ?",
                Boolean.class, shop)).as("stock never negative").isTrue();
    }

    private int call(String bearer, String path, String body) throws Exception {
        return mvc.perform(post(path).header(HttpHeaders.AUTHORIZATION, bearer)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse().getStatus();
    }
}
