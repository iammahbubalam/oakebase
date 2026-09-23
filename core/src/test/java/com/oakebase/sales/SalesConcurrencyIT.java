package com.oakebase.sales;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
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

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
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
    private ObjectMapper json;

    private String bearer;
    private UUID organization;
    private UUID branch;
    private UUID warehouse;
    private UUID baseUom;
    private UUID product;
    private UUID customer;

    private static String unique(String prefix) {
        return prefix + (System.nanoTime() % 1000000);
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
}
