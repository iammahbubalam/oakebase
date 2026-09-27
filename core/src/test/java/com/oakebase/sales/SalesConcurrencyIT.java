package com.oakebase.sales;

import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import com.oakebase.support.UniqueCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * The four races plan 14 itself named (its own "Tests" section): two concurrent deliveries racing a
 * {@code SalesOrderLine}'s remaining capacity, two concurrent invoices racing a {@code DeliveryLine}'s
 * unbilled remainder, two concurrent receipts racing an invoice's remaining balance, and two
 * concurrent quick sales racing the last unit of stock. Mirrors
 * {@code purchasing.PurchasingConcurrencyIT} exactly — driven through {@code MockMvc} from two
 * threads, not by calling the package-private application services directly, since this module
 * publishes no {@code api/} surface for another test package to reach and HTTP is exactly the
 * boundary a real concurrent caller would race across.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("sales concurrency")
class SalesConcurrencyIT extends AbstractIntegrationTest {

    private static final String SALES_ORDERS = "/api/v1/sales-orders";
    private static final String DELIVERIES = "/api/v1/deliveries";
    private static final String SALES_INVOICES = "/api/v1/sales-invoices";
    private static final String CUSTOMER_RECEIPTS = "/api/v1/customer-receipts";
    private static final String QUICK_SALE = "/api/v1/sales-orders/quick-sale";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private DataSource dataSource;
    @Autowired
    private ObjectMapper json;

    private String bearer;
    private UUID organization;
    private UUID branch;
    private UUID warehouse;
    private UUID baseUom;
    private UUID product;
    private UUID customer;

    private static String unique(String prefix) {
        return UniqueCode.of(prefix);
    }

    @BeforeEach
    void seed() {
        organization = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Race Co') RETURNING id
                """, UUID.class, unique("RC"));
        bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));

        branch = jdbc.queryForObject("""
                INSERT INTO organization.branch (organization_id, code, name) VALUES (?, ?, 'HQ')
                RETURNING id
                """, UUID.class, organization, unique("BR"));

        warehouse = jdbc.queryForObject("""
                INSERT INTO organization.warehouse (organization_id, code, name) VALUES (?, ?, 'Main')
                RETURNING id
                """, UUID.class, organization, unique("WH"));

        baseUom = jdbc.queryForObject("""
                INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre') RETURNING id
                """, UUID.class, unique("L"));

        product = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id)
                VALUES (?, ?, 'Milk', ?) RETURNING id
                """, UUID.class, organization, unique("MILK"), baseUom);

        jdbc.update("""
                INSERT INTO inventory.stock_balance (warehouse_id, product_id, quantity_on_hand, avg_unit_cost)
                VALUES (?, ?, 1000, 50.0000)
                """, warehouse, product);

        customer = jdbc.queryForObject("""
                INSERT INTO customer.customer (organization_id, code, name) VALUES (?, ?, 'Shop A')
                RETURNING id
                """, UUID.class, organization, unique("CUST"));

        account("5000", "COGS", "EXPENSE", "DEBIT", "COGS");
        account("1300", "Inventory", "ASSET", "DEBIT", "INVENTORY");
        account("1100", "Accounts Receivable", "ASSET", "DEBIT", "AR_CONTROL");
        account("4000", "Sales Revenue", "INCOME", "CREDIT", "SALES_REVENUE");
        account("1010", "Cash", "ASSET", "DEBIT", "CASH");

        UUID fiscalYear = jdbc.queryForObject("""
                INSERT INTO accounting.fiscal_year (organization_id, label, starts_on, ends_on)
                VALUES (?, '2026-2027', DATE '2026-07-01', DATE '2027-06-30') RETURNING id
                """, UUID.class, organization);
        jdbc.update("""
                INSERT INTO accounting.fiscal_period (fiscal_year_id, period_no, starts_on, ends_on)
                VALUES (?, 1, DATE '2026-07-01', DATE '2027-06-30')
                """, fiscalYear);
    }

    private void account(String code, String name, String type, String normal, String role) {
        jdbc.update("""
                INSERT INTO accounting.account
                    (organization_id, code, name, account_type, normal_balance, role)
                VALUES (?, ?, ?, ?, ?, ?)
                """, organization, code, name, type, normal, role);
    }

    private ResultActions perform(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer));
    }

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    private MvcResult postJson(String path, String key, String contentJson) throws Exception {
        return perform(post(path).header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content(contentJson))
                .andReturn();
    }

    /** Every concurrent attempt needs its own Idempotency-Key — this test is proving the row lock
     *  closes the race, not re-testing idempotency replay (that's each module's own *ApiIT job). */
    private String key() {
        return UUID.randomUUID().toString();
    }

    private JsonNode createAndConfirmOrder(String quantity, String unitPrice) throws Exception {
        MvcResult created = postJson(SALES_ORDERS, key(), """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":%s,"unitPrice":%s}]}
                """.formatted(organization, branch, warehouse, customer, product, baseUom,
                quantity, unitPrice));
        assertThat(created.getResponse().getStatus()).isEqualTo(201);
        UUID orderId = UUID.fromString(body(created).get("id").stringValue());
        MvcResult confirmed = perform(post(SALES_ORDERS + "/" + orderId + "/confirm")
                        .header("Idempotency-Key", key()))
                .andReturn();
        assertThat(confirmed.getResponse().getStatus()).isEqualTo(200);
        return body(confirmed);
    }

    @Test
    @DisplayName("two concurrent deliveries each requesting a sales order line's full remaining "
            + "capacity: exactly one succeeds, the loser gets OVER_DELIVERY, delivered quantity "
            + "never exceeds ordered")
    void concurrentOverDeliveryIsRacedNotDoubleApplied() throws Exception {
        // Ordered 15 so the winner's 10-unit delivery leaves the line PARTIALLY_DELIVERED with 5
        // remaining — the loser must be refused for exceeding the line's *remaining* capacity
        // (OVER_DELIVERY), not because the order stopped being deliverable at all.
        JsonNode order = createAndConfirmOrder("15", "70.0000");
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());

        String deliverBody = """
                {"salesOrderId":"%s","occurredAt":"2026-09-22T14:00:00Z",
                 "lines":[{"salesOrderLineId":"%s","quantity":10}]}
                """.formatted(orderId, lineId);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Callable<MvcResult> attempt = () -> {
                ready.countDown();
                go.await();
                return postJson(DELIVERIES, key(), deliverBody);
            };
            Future<MvcResult> a = pool.submit(attempt);
            Future<MvcResult> b = pool.submit(attempt);
            ready.await();
            go.countDown();

            List<MvcResult> results = List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS));
            long successes = results.stream().filter(r -> r.getResponse().getStatus() == 201).count();
            long overDeliveries = results.stream().filter(r -> r.getResponse().getStatus() == 409).count();

            assertThat(successes).isEqualTo(1);
            assertThat(overDeliveries).isEqualTo(1);
            for (MvcResult result : results) {
                if (result.getResponse().getStatus() == 409) {
                    assertThat(body(result).get("code").stringValue()).isEqualTo("SALES.OVER_DELIVERY");
                }
            }

            assertThat(jdbc.queryForObject(
                    "select delivered_quantity from sales.sales_order_line where id = ?",
                    BigDecimal.class, lineId)).isEqualByComparingTo("10");
            assertThat(jdbc.queryForObject(
                    "select count(*) from sales.delivery where sales_order_id = ?",
                    Integer.class, orderId)).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("an invoice and a reversal racing the same delivery line: exactly one succeeds, "
            + "never both — module-auditor, second pass, live: without a lock shared with "
            + "SalesInvoiceService.doRecord, both returned 201, billing AR and revenue for stock "
            + "that also physically returned to the warehouse")
    void concurrentInvoiceAndReverseAreRacedNotBothApplied() throws Exception {
        JsonNode order = createAndConfirmOrder("10", "70.0000");
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());

        MvcResult deliveryResult = postJson(DELIVERIES, key(), """
                {"salesOrderId":"%s","occurredAt":"2026-09-22T14:00:00Z",
                 "lines":[{"salesOrderLineId":"%s","quantity":10}]}
                """.formatted(orderId, lineId));
        assertThat(deliveryResult.getResponse().getStatus()).isEqualTo(201);
        UUID deliveryId = UUID.fromString(body(deliveryResult).get("id").stringValue());
        UUID deliveryLineId = UUID.fromString(body(deliveryResult).get("lines").get(0).get("id").stringValue());

        String invoiceBody = """
                {"organizationId":"%s","branchId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-23T09:00:00Z",
                 "lines":[{"deliveryLineId":"%s","quantity":10,"unitPrice":70.0000}]}
                """.formatted(organization, branch, customer, deliveryLineId);
        String reverseBody = """
                {"occurredAt":"2026-09-23T10:00:00Z"}
                """;

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Callable<MvcResult> invoiceAttempt = () -> {
                ready.countDown();
                go.await();
                return postJson(SALES_INVOICES, key(), invoiceBody);
            };
            Callable<MvcResult> reverseAttempt = () -> {
                ready.countDown();
                go.await();
                return postJson(DELIVERIES + "/" + deliveryId + "/reverse", key(), reverseBody);
            };
            Future<MvcResult> invoiceFuture = pool.submit(invoiceAttempt);
            Future<MvcResult> reverseFuture = pool.submit(reverseAttempt);
            ready.await();
            go.countDown();

            MvcResult invoiceResult = invoiceFuture.get(10, TimeUnit.SECONDS);
            MvcResult reverseResult = reverseFuture.get(10, TimeUnit.SECONDS);

            boolean invoiceWon = invoiceResult.getResponse().getStatus() == 201;
            boolean reverseWon = reverseResult.getResponse().getStatus() == 201;
            assertThat(invoiceWon ^ reverseWon)
                    .as("exactly one of the invoice and the reversal must succeed, never both, never neither: "
                            + "invoice=" + invoiceResult.getResponse().getStatus()
                            + " reverse=" + reverseResult.getResponse().getStatus())
                    .isTrue();
            if (!invoiceWon) {
                assertThat(invoiceResult.getResponse().getStatus()).isEqualTo(409);
                assertThat(body(invoiceResult).get("code").stringValue())
                        .isEqualTo("SALES.DELIVERY_LINE_NOT_INVOICEABLE");
            }
            if (!reverseWon) {
                assertThat(reverseResult.getResponse().getStatus()).isEqualTo(409);
                assertThat(body(reverseResult).get("code").stringValue())
                        .isEqualTo("SALES.DELIVERY_ALREADY_INVOICED");
            }

            Integer invoiceLineCount = jdbc.queryForObject(
                    "select count(*) from sales.sales_invoice_line where delivery_line_id = ?",
                    Integer.class, deliveryLineId);
            Integer reversalCount = jdbc.queryForObject(
                    "select count(*) from sales.delivery where reversal_of_id = ?",
                    Integer.class, deliveryId);
            assertThat(invoiceLineCount).isEqualTo(invoiceWon ? 1 : 0);
            assertThat(reversalCount).isEqualTo(reverseWon ? 1 : 0);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("two concurrent invoices each individually within a delivery line's quantity, but "
            + "together exceeding it: exactly one succeeds, the loser gets INVOICE_EXCEEDS_DELIVERY, "
            + "billed quantity never exceeds delivered")
    void concurrentInvoiceDoubleBillingIsRacedNotDoubleApplied() throws Exception {
        JsonNode order = createAndConfirmOrder("20", "70.0000");
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());

        MvcResult deliveryResult = postJson(DELIVERIES, key(), """
                {"salesOrderId":"%s","occurredAt":"2026-09-22T14:00:00Z",
                 "lines":[{"salesOrderLineId":"%s","quantity":20}]}
                """.formatted(orderId, lineId));
        assertThat(deliveryResult.getResponse().getStatus()).isEqualTo(201);
        UUID deliveryLineId = UUID.fromString(body(deliveryResult).get("lines").get(0).get("id").stringValue());

        // 20 delivered; two invoice lines of 15 each individually fit, but together would be 30.
        String invoiceBodyA = """
                {"organizationId":"%s","branchId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-23T09:00:00Z",
                 "lines":[{"deliveryLineId":"%s","quantity":15,"unitPrice":70.0000}]}
                """.formatted(organization, branch, customer, deliveryLineId);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Callable<MvcResult> attempt = () -> {
                ready.countDown();
                go.await();
                return postJson(SALES_INVOICES, key(), invoiceBodyA);
            };
            Future<MvcResult> a = pool.submit(attempt);
            Future<MvcResult> b = pool.submit(attempt);
            ready.await();
            go.countDown();

            List<MvcResult> results = List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS));
            long successes = results.stream().filter(r -> r.getResponse().getStatus() == 201).count();
            long exceedsDelivery = results.stream().filter(r -> r.getResponse().getStatus() == 409).count();

            assertThat(successes).isEqualTo(1);
            assertThat(exceedsDelivery).isEqualTo(1);
            for (MvcResult result : results) {
                if (result.getResponse().getStatus() == 409) {
                    assertThat(body(result).get("code").stringValue())
                            .isEqualTo("SALES.INVOICE_EXCEEDS_DELIVERY");
                }
            }

            assertThat(jdbc.queryForObject(
                    "select coalesce(sum(quantity), 0) from sales.sales_invoice_line "
                            + "where delivery_line_id = ?",
                    BigDecimal.class, deliveryLineId)).isEqualByComparingTo("15");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("two concurrent receipts each individually within an invoice's remaining balance, "
            + "but together exceeding it: exactly one succeeds, the loser gets "
            + "ALLOCATION_EXCEEDS_REMAINING_BALANCE")
    void concurrentReceiptsAgainstTheSameInvoiceAreRacedNotDoubleAllocated() throws Exception {
        JsonNode order = createAndConfirmOrder("10", "100.0000"); // total 1000
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());

        MvcResult deliveryResult = postJson(DELIVERIES, key(), """
                {"salesOrderId":"%s","occurredAt":"2026-09-22T14:00:00Z",
                 "lines":[{"salesOrderLineId":"%s","quantity":10}]}
                """.formatted(orderId, lineId));
        UUID deliveryLineId = UUID.fromString(body(deliveryResult).get("lines").get(0).get("id").stringValue());

        MvcResult invoiceResult = postJson(SALES_INVOICES, key(), """
                {"organizationId":"%s","branchId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-23T09:00:00Z",
                 "lines":[{"deliveryLineId":"%s","quantity":10,"unitPrice":100.0000}]}
                """.formatted(organization, branch, customer, deliveryLineId));
        assertThat(invoiceResult.getResponse().getStatus()).isEqualTo(201);
        UUID invoiceId = UUID.fromString(body(invoiceResult).get("id").stringValue());

        // 1000 owed; two receipts of 700 each individually fit, but together would be 1400.
        String receiptBody = """
                {"organizationId":"%s","branchId":"%s","customerId":"%s","amount":700.0000,
                 "paymentMethod":"CASH","occurredAt":"2026-09-25T09:00:00Z",
                 "paidDocumentType":"SALES_INVOICE","paidDocumentId":"%s"}
                """.formatted(organization, branch, customer, invoiceId);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Callable<MvcResult> attempt = () -> {
                ready.countDown();
                go.await();
                return postJson(CUSTOMER_RECEIPTS, key(), receiptBody);
            };
            Future<MvcResult> a = pool.submit(attempt);
            Future<MvcResult> b = pool.submit(attempt);
            ready.await();
            go.countDown();

            List<MvcResult> results = List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS));
            long successes = results.stream().filter(r -> r.getResponse().getStatus() == 201).count();
            long rejected = results.stream().filter(r -> r.getResponse().getStatus() == 409).count();

            assertThat(successes).isEqualTo(1);
            assertThat(rejected).isEqualTo(1);
            for (MvcResult result : results) {
                if (result.getResponse().getStatus() == 409) {
                    assertThat(body(result).get("code").stringValue())
                            .isEqualTo("ACCOUNTING.ALLOCATION_EXCEEDS_REMAINING_BALANCE");
                }
            }

            assertThat(jdbc.queryForObject(
                    "select count(*) from sales.customer_receipt where customer_id = ?",
                    Integer.class, customer)).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("two concurrent quick sales for the last unit of stock: exactly one succeeds, the "
            + "loser gets INSUFFICIENT_STOCK, stock never goes negative")
    void concurrentQuickSalesForTheLastUnitAreRacedNotDoubleSold() throws Exception {
        UUID lastUnitProduct = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id)
                VALUES (?, ?, 'Scarce Milk', ?) RETURNING id
                """, UUID.class, organization, unique("SCARCE"), baseUom);
        jdbc.update("""
                INSERT INTO inventory.stock_balance (warehouse_id, product_id, quantity_on_hand, avg_unit_cost)
                VALUES (?, ?, 5, 50.0000)
                """, warehouse, lastUnitProduct);

        String quickSaleBody = """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T14:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":5,"unitPrice":75.0000}]}
                """.formatted(organization, branch, warehouse, customer, lastUnitProduct, baseUom);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Callable<MvcResult> attempt = () -> {
                ready.countDown();
                go.await();
                return postJson(QUICK_SALE, key(), quickSaleBody);
            };
            Future<MvcResult> a = pool.submit(attempt);
            Future<MvcResult> b = pool.submit(attempt);
            ready.await();
            go.countDown();

            List<MvcResult> results = List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS));
            long successes = results.stream().filter(r -> r.getResponse().getStatus() == 201).count();
            long insufficientStock = results.stream().filter(r -> r.getResponse().getStatus() == 409).count();

            assertThat(successes).isEqualTo(1);
            assertThat(insufficientStock).isEqualTo(1);
            for (MvcResult result : results) {
                if (result.getResponse().getStatus() == 409) {
                    assertThat(body(result).get("code").stringValue())
                            .isEqualTo("INVENTORY.INSUFFICIENT_STOCK");
                }
            }

            assertThat(jdbc.queryForObject(
                    "select quantity_on_hand from inventory.stock_balance where warehouse_id = ? and product_id = ?",
                    BigDecimal.class, warehouse, lastUnitProduct)).isEqualByComparingTo("0");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("two orders listing the same two products in opposite order, confirmed at once, do "
            + "not deadlock — module-auditor, third pass, live: reserve() sorts its own batch-row "
            + "locks within one call, but nothing sorted the sequence of reserve() calls across an "
            + "order's own lines, so two confirms could lock the same two stock_balance rows in "
            + "opposite order; reproduced 30/30 runs as a genuine Postgres deadlock before the fix")
    void concurrentMultiLineConfirmsDoNotDeadlock() throws Exception {
        UUID productB = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id)
                VALUES (?, ?, 'Butter', ?) RETURNING id
                """, UUID.class, organization, unique("BUTTER"), baseUom);
        jdbc.update("""
                INSERT INTO inventory.stock_balance (warehouse_id, product_id, quantity_on_hand, avg_unit_cost)
                VALUES (?, ?, 1000, 50.0000)
                """, warehouse, productB);

        MvcResult createdA = postJson(SALES_ORDERS, key(), """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":5,"unitPrice":70.0000},
                           {"productId":"%s","uomId":"%s","quantity":5,"unitPrice":90.0000}]}
                """.formatted(organization, branch, warehouse, customer, product, baseUom,
                productB, baseUom));
        assertThat(createdA.getResponse().getStatus()).isEqualTo(201);
        UUID orderAId = UUID.fromString(body(createdA).get("id").stringValue());

        MvcResult createdB = postJson(SALES_ORDERS, key(), """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":5,"unitPrice":90.0000},
                           {"productId":"%s","uomId":"%s","quantity":5,"unitPrice":70.0000}]}
                """.formatted(organization, branch, warehouse, customer, productB, baseUom,
                product, baseUom));
        assertThat(createdB.getResponse().getStatus()).isEqualTo(201);
        UUID orderBId = UUID.fromString(body(createdB).get("id").stringValue());

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Callable<MvcResult> confirmA = () -> {
                ready.countDown();
                go.await();
                return perform(post(SALES_ORDERS + "/" + orderAId + "/confirm")
                                .header("Idempotency-Key", key()))
                        .andReturn();
            };
            Callable<MvcResult> confirmB = () -> {
                ready.countDown();
                go.await();
                return perform(post(SALES_ORDERS + "/" + orderBId + "/confirm")
                                .header("Idempotency-Key", key()))
                        .andReturn();
            };
            Future<MvcResult> a = pool.submit(confirmA);
            Future<MvcResult> b = pool.submit(confirmB);
            ready.await();
            go.countDown();

            MvcResult resultA = a.get(15, TimeUnit.SECONDS);
            MvcResult resultB = b.get(15, TimeUnit.SECONDS);

            assertThat(resultA.getResponse().getStatus())
                    .as("order A confirm: " + resultA.getResponse().getContentAsString()).isEqualTo(200);
            assertThat(resultB.getResponse().getStatus())
                    .as("order B confirm: " + resultB.getResponse().getContentAsString()).isEqualTo(200);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("two concurrent reversals of the same delivery: exactly one succeeds, the loser gets "
            + "DELIVERY_ALREADY_REVERSED, never a raw constraint violation — module-auditor, third "
            + "pass, live: the existsByReversalOfId check ran before the delivery-line lock, so the "
            + "loser reached order.recordReversal a second time and hit the raw "
            + "sales_order_line_delivered_not_negative CHECK constraint instead")
    void concurrentDoubleReversalGetsTheCorrectErrorCode() throws Exception {
        JsonNode order = createAndConfirmOrder("10", "70.0000");
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());

        MvcResult deliveryResult = postJson(DELIVERIES, key(), """
                {"salesOrderId":"%s","occurredAt":"2026-09-22T14:00:00Z",
                 "lines":[{"salesOrderLineId":"%s","quantity":10}]}
                """.formatted(orderId, lineId));
        assertThat(deliveryResult.getResponse().getStatus()).isEqualTo(201);
        UUID deliveryId = UUID.fromString(body(deliveryResult).get("id").stringValue());

        String reverseBody = """
                {"occurredAt":"2026-09-23T10:00:00Z"}
                """;

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Callable<MvcResult> attempt = () -> {
                ready.countDown();
                go.await();
                return postJson(DELIVERIES + "/" + deliveryId + "/reverse", key(), reverseBody);
            };
            Future<MvcResult> a = pool.submit(attempt);
            Future<MvcResult> b = pool.submit(attempt);
            ready.await();
            go.countDown();

            List<MvcResult> results = List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS));
            long successes = results.stream().filter(r -> r.getResponse().getStatus() == 201).count();
            assertThat(successes).isEqualTo(1);
            for (MvcResult result : results) {
                if (result.getResponse().getStatus() != 201) {
                    assertThat(result.getResponse().getStatus()).isEqualTo(409);
                    assertThat(body(result).get("code").stringValue())
                            .isEqualTo("SALES.DELIVERY_ALREADY_REVERSED");
                }
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("delivering one order and confirming another for the same batch-tracked product do "
            + "not deadlock, even when FEFO consumption order and reserve()'s own batch-id lock order "
            + "differ within that one product — module-auditor, fourth pass, live: the round-3 "
            + "product-id sort only closed the cross-product case; consuming reservations in FEFO "
            + "order instead of batch-id order deadlocked against a concurrent reserve() on the same "
            + "product, since a later-received batch can easily expire sooner than an earlier one")
    void concurrentDeliverAndConfirmOnSameProductDoNotDeadlock() throws Exception {
        UUID batchProduct = jdbc.queryForObject("""
                INSERT INTO catalog.product
                    (organization_id, code, name, base_uom_id, is_batch_tracked, shelf_life_days)
                VALUES (?, ?, 'Deadlock Milk', ?, true, 90) RETURNING id
                """, UUID.class, organization, unique("DLMILK"), baseUom);
        // batchY is created first (earlier/smaller UUIDv7) but expires LATER; batchX is created
        // second (later/larger UUIDv7) but expires SOONER — ordinary for a dairy distributor
        // (different suppliers, different shelf lives), and exactly what makes FEFO order and
        // batch-id order diverge for one product.
        UUID batchY = jdbc.queryForObject("""
                INSERT INTO inventory.batch (product_id, batch_no, manufactured_on, expires_on, status)
                VALUES (?, ?, CURRENT_DATE - 10, CURRENT_DATE + 60, 'ACTIVE') RETURNING id
                """, UUID.class, batchProduct, unique("LOTY"));
        UUID batchX = jdbc.queryForObject("""
                INSERT INTO inventory.batch (product_id, batch_no, manufactured_on, expires_on, status)
                VALUES (?, ?, CURRENT_DATE - 5, CURRENT_DATE + 30, 'ACTIVE') RETURNING id
                """, UUID.class, batchProduct, unique("LOTX"));
        assertThat(batchY.compareTo(batchX))
                .as("batchY must sort before batchX by id for this repro to exercise the right case")
                .isLessThan(0);

        jdbc.update("""
                INSERT INTO inventory.stock_balance (warehouse_id, product_id, batch_id, quantity_on_hand, avg_unit_cost)
                VALUES (?, ?, ?, 5, 50.0000)
                """, warehouse, batchProduct, batchX);
        jdbc.update("""
                INSERT INTO inventory.stock_balance (warehouse_id, product_id, batch_id, quantity_on_hand, avg_unit_cost)
                VALUES (?, ?, ?, 20, 50.0000)
                """, warehouse, batchProduct, batchY);

        // Order A: 8 units. FEFO draws X (expires sooner) first, exhausting it, then 3 from Y — the
        // reservation rows are created in that order, so A's own reservation-id order is X-then-Y.
        MvcResult createdA = postJson(SALES_ORDERS, key(), """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":8,"unitPrice":70.0000}]}
                """.formatted(organization, branch, warehouse, customer, batchProduct, baseUom));
        assertThat(createdA.getResponse().getStatus()).isEqualTo(201);
        UUID orderAId = UUID.fromString(body(createdA).get("id").stringValue());
        perform(post(SALES_ORDERS + "/" + orderAId + "/confirm").header("Idempotency-Key", key()));
        UUID lineAId = UUID.fromString(
                body(perform(get(SALES_ORDERS + "/" + orderAId)).andReturn())
                        .get("lines").get(0).get("id").stringValue());

        // Order B: 2 units, confirmed concurrently with A's delivery. reserve() locks every candidate
        // batch with an existing balance row sorted by batch id (Y then X) regardless of how much it
        // ultimately draws from each — X is already fully reserved by A, so B draws only from Y, but
        // still takes X's lock too, in id order.
        MvcResult createdB = postJson(SALES_ORDERS, key(), """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":2,"unitPrice":70.0000}]}
                """.formatted(organization, branch, warehouse, customer, batchProduct, baseUom));
        assertThat(createdB.getResponse().getStatus()).isEqualTo(201);
        UUID orderBId = UUID.fromString(body(createdB).get("id").stringValue());

        // Deterministic, not a timing race: a blocker connection holds batch X's balance row, so
        // deliver A is parked on X before confirm B ever starts. Deliver A starts FIRST, on purpose:
        // with the (productId, batchId) consume sort reverted, A consumes in FEFO order (X first) and
        // queues on X holding no stock row; B then locks Y (in its own batch-id order) and queues
        // behind A on X. Released, A gets X and reaches for Y — held by B, which is waiting on A:
        // a genuine cycle, mapped to 503 COMMON.CONCURRENT_CONTENTION. With the fix, A takes Y
        // before it ever queues on X, so B waits on A for Y and nothing can cycle. Starting B first
        // instead would let B win X by FIFO order and finish, hiding the bug.
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try (Connection blocker = dataSource.getConnection()) {
            blocker.setAutoCommit(false);
            hold(blocker, """
                    select 1 from inventory.stock_balance
                    where warehouse_id = ? and product_id = ? and batch_id = ? for update
                    """, warehouse, batchProduct, batchX);

            Future<MvcResult> a = pool.submit(() -> postJson(DELIVERIES, key(), """
                    {"salesOrderId":"%s","occurredAt":"2026-09-22T14:00:00Z",
                     "lines":[{"salesOrderLineId":"%s","quantity":8}]}
                    """.formatted(orderAId, lineAId)));
            awaitWaiters(1); // deliver A is queued on X (holding Y too, with the fix)
            Future<MvcResult> b = pool.submit(() ->
                    perform(post(SALES_ORDERS + "/" + orderBId + "/confirm")
                            .header("Idempotency-Key", key()))
                            .andReturn());
            awaitWaiters(2); // confirm B is queued too — on Y behind A (fixed), or on X holding Y (bug)
            blocker.rollback();

            MvcResult resultA = a.get(20, TimeUnit.SECONDS);
            MvcResult resultB = b.get(20, TimeUnit.SECONDS);

            assertThat(resultA.getResponse().getStatus())
                    .as("deliver A: " + resultA.getResponse().getContentAsString()).isEqualTo(201);
            assertThat(resultB.getResponse().getStatus())
                    .as("confirm B: " + resultB.getResponse().getContentAsString()).isEqualTo(200);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("a staged sales invoice and a fully-paid quick sale of a different product, run at "
            + "once, do not deadlock — module-auditor, fifth pass, live: quick-sale used to lock the "
            + "fiscal period (posting COGS during its own delivery step) before grabbing its own "
            + "SINV- number, while a staged invoice locked SINV- first and the period second; "
            + "reproduced as a genuine Postgres deadlock (no shared product needed — the two never "
            + "contend for stock, only for the sequence row and the period row, in opposite order)")
    void concurrentQuickSaleAndStagedInvoiceDoNotDeadlock() throws Exception {
        JsonNode order = createAndConfirmOrder("10", "70.0000");
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());
        MvcResult deliveryResult = postJson(DELIVERIES, key(), """
                {"salesOrderId":"%s","occurredAt":"2026-09-22T14:00:00Z",
                 "lines":[{"salesOrderLineId":"%s","quantity":10}]}
                """.formatted(orderId, lineId));
        assertThat(deliveryResult.getResponse().getStatus()).isEqualTo(201);
        UUID deliveryLineId = UUID.fromString(
                body(deliveryResult).get("lines").get(0).get("id").stringValue());

        UUID productB = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id)
                VALUES (?, ?, 'Butter', ?) RETURNING id
                """, UUID.class, organization, unique("BUTTER2"), baseUom);
        jdbc.update("""
                INSERT INTO inventory.stock_balance (warehouse_id, product_id, quantity_on_hand, avg_unit_cost)
                VALUES (?, ?, 1000, 50.0000)
                """, warehouse, productB);

        String invoiceBody = """
                {"organizationId":"%s","branchId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-23T09:00:00Z",
                 "lines":[{"deliveryLineId":"%s","quantity":10,"unitPrice":70.0000}]}
                """.formatted(organization, branch, customer, deliveryLineId);
        String quickSaleBody = """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T14:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":2,"unitPrice":90.0000}],
                 "amountPaidNow":180.0000,"paymentMethod":"CASH"}
                """.formatted(organization, branch, warehouse, customer, productB, baseUom);

        // Deterministic, not a timing race: a blocker connection holds the organization's one fiscal
        // period row, which both commands lock FOR UPDATE when they post. The quick sale starts
        // FIRST and is parked on the period (at its delivery's COGS posting) before the staged
        // invoice starts. With the up-front sequence grab reverted, the quick sale does not yet hold
        // SINV- at that point; the staged invoice takes SINV- and queues on the period behind it.
        // Released, the quick sale gets the period and reaches for SINV- — held by the invoice,
        // which is waiting on the period: a genuine cycle, 503 COMMON.CONCURRENT_CONTENTION. With the
        // fix, the quick sale already holds SINV-, so the invoice queues on SINV- behind it and
        // nothing can cycle. Starting the invoice first would let it win the period by FIFO order
        // and finish before the quick sale ever wanted SINV-, hiding the bug.
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try (Connection blocker = dataSource.getConnection()) {
            blocker.setAutoCommit(false);
            hold(blocker, """
                    select 1 from accounting.fiscal_period fp
                    join accounting.fiscal_year fy on fy.id = fp.fiscal_year_id
                    where fy.organization_id = ? for update of fp
                    """, organization);

            Future<MvcResult> b = pool.submit(() -> postJson(QUICK_SALE, key(), quickSaleBody));
            awaitWaiters(1); // quick sale is queued on the period (already holding SINV-, with the fix)
            Future<MvcResult> a = pool.submit(() -> postJson(SALES_INVOICES, key(), invoiceBody));
            awaitWaiters(2); // invoice is queued too — on SINV- (fixed), or on the period holding SINV- (bug)
            blocker.rollback();

            MvcResult invoiceResult = a.get(20, TimeUnit.SECONDS);
            MvcResult quickSaleResult = b.get(20, TimeUnit.SECONDS);

            assertThat(invoiceResult.getResponse().getStatus())
                    .as("staged invoice: " + invoiceResult.getResponse().getContentAsString())
                    .isEqualTo(201);
            assertThat(quickSaleResult.getResponse().getStatus())
                    .as("quick sale: " + quickSaleResult.getResponse().getContentAsString())
                    .isEqualTo(201);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("a staged delivery and a quick sale of the same product, run at once, do not "
            + "deadlock — module-auditor, fifth pass, live: quick-sale used to lock stock (via "
            + "confirm's own reserve()) before grabbing its own DLV- number, while a staged delivery "
            + "locked DLV- first and stock second; reproduced as a genuine Postgres deadlock")
    void concurrentQuickSaleAndStagedDeliveryDoNotDeadlock() throws Exception {
        UUID sharedProduct = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id)
                VALUES (?, ?, 'Shared Milk', ?) RETURNING id
                """, UUID.class, organization, unique("SHMILK"), baseUom);
        jdbc.update("""
                INSERT INTO inventory.stock_balance (warehouse_id, product_id, quantity_on_hand, avg_unit_cost)
                VALUES (?, ?, 1000, 50.0000)
                """, warehouse, sharedProduct);

        MvcResult createdA = postJson(SALES_ORDERS, key(), """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":5,"unitPrice":70.0000}]}
                """.formatted(organization, branch, warehouse, customer, sharedProduct, baseUom));
        assertThat(createdA.getResponse().getStatus()).isEqualTo(201);
        UUID orderAId = UUID.fromString(body(createdA).get("id").stringValue());
        MvcResult confirmedA = perform(post(SALES_ORDERS + "/" + orderAId + "/confirm")
                        .header("Idempotency-Key", key()))
                .andReturn();
        assertThat(confirmedA.getResponse().getStatus()).isEqualTo(200);
        UUID lineAId = UUID.fromString(body(confirmedA).get("lines").get(0).get("id").stringValue());

        String deliverBody = """
                {"salesOrderId":"%s","occurredAt":"2026-09-22T14:00:00Z",
                 "lines":[{"salesOrderLineId":"%s","quantity":5}]}
                """.formatted(orderAId, lineAId);
        String quickSaleBody = """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T14:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":5,"unitPrice":90.0000}]}
                """.formatted(organization, branch, warehouse, customer, sharedProduct, baseUom);

        // Deterministic, not a timing race: a blocker connection holds the shared product's balance
        // row. The quick sale starts FIRST and is parked on it (at its confirm's reserve()) before
        // the staged delivery starts. With the up-front sequence grab reverted, the quick sale does
        // not yet hold DLV- at that point; the staged delivery takes DLV- and queues on the balance
        // row behind it. Released, the quick sale gets the row and reaches for DLV- — held by the
        // delivery, which is waiting on the row: a genuine cycle, 503 COMMON.CONCURRENT_CONTENTION.
        // With the fix, the quick sale already holds DLV-, so the delivery queues on DLV- behind it
        // and nothing can cycle. Starting the delivery first would let it win the row by FIFO order
        // and finish before the quick sale ever wanted DLV-, hiding the bug.
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try (Connection blocker = dataSource.getConnection()) {
            blocker.setAutoCommit(false);
            hold(blocker, """
                    select 1 from inventory.stock_balance
                    where warehouse_id = ? and product_id = ? for update
                    """, warehouse, sharedProduct);

            Future<MvcResult> b = pool.submit(() -> postJson(QUICK_SALE, key(), quickSaleBody));
            awaitWaiters(1); // quick sale is queued on the balance row (already holding DLV-, with the fix)
            Future<MvcResult> a = pool.submit(() -> postJson(DELIVERIES, key(), deliverBody));
            awaitWaiters(2); // delivery is queued too — on DLV- (fixed), or on the row holding DLV- (bug)
            blocker.rollback();

            MvcResult deliverResult = a.get(20, TimeUnit.SECONDS);
            MvcResult quickSaleResult = b.get(20, TimeUnit.SECONDS);

            assertThat(deliverResult.getResponse().getStatus())
                    .as("staged deliver: " + deliverResult.getResponse().getContentAsString())
                    .isEqualTo(201);
            assertThat(quickSaleResult.getResponse().getStatus())
                    .as("quick sale: " + quickSaleResult.getResponse().getContentAsString())
                    .isEqualTo(201);
        } finally {
            pool.shutdownNow();
        }
    }

    // ------------------------------------------------ blocker-connection helpers
    //
    // Same shape as PurchasingConcurrencyIT/AccountingPostingIT: a raw connection holds the shared
    // row, each side of the race is started in turn and awaited into Postgres's own lock queue, then
    // the blocker lets go — so the three deadlock tests above prove the race was actually contended,
    // not merely that two threads happened to finish.

    /** Takes the row lock {@code sql} names on {@code blocker}, held until it rolls back. */
    private static void hold(Connection blocker, String sql, Object... params) throws SQLException {
        try (PreparedStatement ps = blocker.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                ps.setObject(i + 1, params[i]);
            }
            ps.executeQuery();
        }
    }

    private int lockWaiters() {
        return jdbc.queryForObject("""
                select count(*) from pg_stat_activity
                where wait_event_type = 'Lock' and datname = current_database()
                  and cardinality(pg_blocking_pids(pid)) > 0
                """, Integer.class);
    }

    /** Deterministic, not timing-based: waits until Postgres itself reports {@code n} sessions
     *  genuinely blocked on a lock, rather than racing two threads and hoping they overlap. */
    private void awaitWaiters(int n) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5000;
        while (lockWaiters() < n) {
            if (System.currentTimeMillis() > deadline) {
                throw new AssertionError("never saw " + n + " lock waiters");
            }
            Thread.sleep(20);
        }
    }

    // ------------------------------------------------ lock-order regressions (deterministic)
    //
    // The bare two-thread race tests above prove two commands finish; they cannot prove WHICH lock a
    // command takes first, so deleting a lock-ordering fix could leave them green (the three
    // deadlock tests above no longer race bare — they use the blocker connection). These pin the
    // order itself:
    // another connection holds batch Y (the smaller id), the command under test runs until it
    // blocks, and batch X is then probed with NOWAIT. A command that locks in (product, batch) order
    // blocks on Y before ever touching X, so X is free; one that took X first holds it.

    /** A batch-tracked product with batches Y (smaller id, expires later) and X (larger id, expires
     *  sooner), so FEFO order (X first) and lock order (Y first) disagree. Returns
     *  {@code [product, batchY, batchX]}. */
    private UUID[] productWithDivergingBatches(int onHandY, int onHandX) {
        UUID batchProduct = jdbc.queryForObject("""
                INSERT INTO catalog.product
                    (organization_id, code, name, base_uom_id, is_batch_tracked, shelf_life_days)
                VALUES (?, ?, 'Lock Order Milk', ?, true, 90) RETURNING id
                """, UUID.class, organization, unique("LOMILK"), baseUom);
        UUID batchY = jdbc.queryForObject("""
                INSERT INTO inventory.batch (product_id, batch_no, manufactured_on, expires_on, status)
                VALUES (?, ?, CURRENT_DATE - 10, CURRENT_DATE + 60, 'ACTIVE') RETURNING id
                """, UUID.class, batchProduct, unique("LOTY"));
        UUID batchX = jdbc.queryForObject("""
                INSERT INTO inventory.batch (product_id, batch_no, manufactured_on, expires_on, status)
                VALUES (?, ?, CURRENT_DATE - 5, CURRENT_DATE + 30, 'ACTIVE') RETURNING id
                """, UUID.class, batchProduct, unique("LOTX"));
        assertThat(batchY.compareTo(batchX)).as("batchY must sort before batchX").isLessThan(0);
        for (Object[] seed : new Object[][] {{batchY, onHandY}, {batchX, onHandX}}) {
            jdbc.update("""
                    INSERT INTO inventory.stock_balance (warehouse_id, product_id, batch_id, quantity_on_hand, avg_unit_cost)
                    VALUES (?, ?, ?, ?, 50.0000)
                    """, warehouse, batchProduct, seed[0], seed[1]);
        }
        return new UUID[] {batchProduct, batchY, batchX};
    }

    /** Runs {@code command} while another transaction holds {@code heldBatch}'s balance row; once
     *  the command is blocked, reports whether {@code probedBatch}'s row could be locked at that
     *  moment; then releases the hold and returns the command's own result alongside. */
    private record LockProbe(boolean probedBatchWasFree, MvcResult result) {
    }

    private LockProbe probeLockOrder(UUID product, UUID heldBatch, UUID probedBatch,
                                     Callable<MvcResult> command) throws Exception {
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try (Connection holder = dataSource.getConnection();
             Statement hold = holder.createStatement()) {
            holder.setAutoCommit(false);
            hold.execute(balanceRowLock(product, heldBatch, ""));
            Future<MvcResult> running = pool.submit(command);
            awaitSomeSessionBlockedOnALock(running);

            boolean free;
            try (Connection prober = dataSource.getConnection();
                 Statement probe = prober.createStatement()) {
                prober.setAutoCommit(false);
                try {
                    probe.execute(balanceRowLock(product, probedBatch, " NOWAIT"));
                    free = true;
                } catch (SQLException e) {
                    assertThat(e.getSQLState()).as("anything but lock_not_available is a broken probe")
                            .isEqualTo("55P03");
                    free = false;
                }
                prober.rollback();
            }
            holder.rollback();
            return new LockProbe(free, running.get(15, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }

    private String balanceRowLock(UUID product, UUID batch, String suffix) {
        return "SELECT 1 FROM inventory.stock_balance WHERE warehouse_id = '" + warehouse
                + "' AND product_id = '" + product + "' AND batch_id = '" + batch + "' FOR UPDATE" + suffix;
    }

    private void awaitSomeSessionBlockedOnALock(Future<MvcResult> running) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            if (running.isDone()) {
                throw new AssertionError("the command finished without ever blocking on the held row: "
                        + running.get().getResponse().getContentAsString());
            }
            Integer waiting = jdbc.queryForObject("""
                    SELECT count(*) FROM pg_stat_activity
                    WHERE datname = current_database() AND wait_event_type = 'Lock'
                    """, Integer.class);
            if (waiting != null && waiting > 0) {
                return;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("the command never blocked on the held row within 10s");
    }

    @Test
    @DisplayName("lock order: a reversal takes every candidate balance of the product in batch-id "
            + "order before posting its receipt — module-auditor, fifth-pass fix, previously untested")
    void reversalLocksCandidateBalancesBeforeItsReceipt() throws Exception {
        UUID[] lot = productWithDivergingBatches(20, 5);
        UUID batchProduct = lot[0];
        UUID batchY = lot[1];
        UUID batchX = lot[2];

        MvcResult created = postJson(SALES_ORDERS, key(), """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":8,"unitPrice":70.0000}]}
                """.formatted(organization, branch, warehouse, customer, batchProduct, baseUom));
        UUID orderId = UUID.fromString(body(created).get("id").stringValue());
        UUID lineId = UUID.fromString(body(created).get("lines").get(0).get("id").stringValue());
        assertThat(perform(post(SALES_ORDERS + "/" + orderId + "/confirm").header("Idempotency-Key", key()))
                .andReturn().getResponse().getStatus()).isEqualTo(200);
        // FEFO draws the 5 units of X, which expires sooner; the reversal's receipt goes back into X.
        MvcResult delivered = postJson(DELIVERIES, key(), """
                {"salesOrderId":"%s","occurredAt":"2026-09-22T14:00:00Z",
                 "lines":[{"salesOrderLineId":"%s","quantity":5}]}
                """.formatted(orderId, lineId));
        assertThat(delivered.getResponse().getStatus()).isEqualTo(201);
        JsonNode delivery = body(delivered);
        assertThat(delivery.get("lines")).hasSize(1);
        assertThat(delivery.get("lines").get(0).get("batchId").stringValue()).isEqualTo(batchX.toString());
        UUID deliveryId = UUID.fromString(delivery.get("id").stringValue());

        LockProbe probe = probeLockOrder(batchProduct, batchY, batchX,
                () -> postJson(DELIVERIES + "/" + deliveryId + "/reverse", key(),
                        "{\"occurredAt\":\"2026-09-22T16:00:00Z\"}"));

        assertThat(probe.probedBatchWasFree())
                .as("blocked on Y with X already held means the receipt locked X before the "
                        + "candidate set was locked in order — the round-5 deadlock is back")
                .isTrue();
        assertThat(probe.result().getResponse().getStatus())
                .as(probe.result().getResponse().getContentAsString()).isEqualTo(201);
    }

    @Test
    @DisplayName("lock order: one delivery of two lines of the same product consumes across both "
            + "lines in batch-id order, not line by line — module-auditor, fifth-pass fix, "
            + "previously untested")
    void deliveryOfTwoLinesOfOneProductLocksInGlobalBatchOrder() throws Exception {
        UUID[] lot = productWithDivergingBatches(20, 5);
        UUID batchProduct = lot[0];
        UUID batchY = lot[1];
        UUID batchX = lot[2];

        // Line 1 (5 units) is reserved first and takes all of X (FEFO); line 2 (3 units) gets Y.
        MvcResult created = postJson(SALES_ORDERS, key(), """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":5,"unitPrice":70.0000},
                          {"productId":"%s","uomId":"%s","quantity":3,"unitPrice":70.0000}]}
                """.formatted(organization, branch, warehouse, customer, batchProduct, baseUom,
                batchProduct, baseUom));
        JsonNode order = body(created);
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        UUID line1 = UUID.fromString(order.get("lines").get(0).get("id").stringValue());
        UUID line2 = UUID.fromString(order.get("lines").get(1).get("id").stringValue());
        assertThat(perform(post(SALES_ORDERS + "/" + orderId + "/confirm").header("Idempotency-Key", key()))
                .andReturn().getResponse().getStatus()).isEqualTo(200);
        assertThat(jdbc.queryForObject("""
                SELECT batch_id FROM inventory.stock_reservation
                WHERE source_doc_line_id = ? AND status = 'ACTIVE'
                """, UUID.class, line1)).as("line 1 must hold X for this repro").isEqualTo(batchX);

        LockProbe probe = probeLockOrder(batchProduct, batchY, batchX,
                () -> postJson(DELIVERIES, key(), """
                        {"salesOrderId":"%s","occurredAt":"2026-09-22T14:00:00Z",
                         "lines":[{"salesOrderLineId":"%s","quantity":5},
                                  {"salesOrderLineId":"%s","quantity":3}]}
                        """.formatted(orderId, line1, line2)));

        assertThat(probe.probedBatchWasFree())
                .as("blocked on Y with X already held means line 1 was consumed before line 2's "
                        + "smaller batch — per-line ordering, the round-5 deadlock is back")
                .isTrue();
        assertThat(probe.result().getResponse().getStatus())
                .as(probe.result().getResponse().getContentAsString()).isEqualTo(201);
    }
}
