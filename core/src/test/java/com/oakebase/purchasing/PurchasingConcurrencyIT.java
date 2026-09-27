package com.oakebase.purchasing;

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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * The two races plan 12's design review proved live before the fixes in
 * {@code PurchaseOrderRepository.findForUpdate} and {@code GoodsReceiptLineRepository.findForUpdate}
 * existed: two concurrent {@code GoodsReceipt}s racing the same {@code PurchaseOrderLine}'s
 * remaining capacity, and two concurrent {@code SupplierInvoice}s racing the same
 * {@code GoodsReceiptLine}'s unbilled remainder. Both are read-then-write invariants with no unique
 * index to fall back on (unlike {@code goods_receipt_reversal_once_idx}'s check-then-act race in
 * {@code PurchasingApiIT.goodsReceiptReversal}) — the row lock is the <em>only</em> thing standing
 * between this and silent over-receipt / double-billing, so this test exercises it under real
 * concurrent load rather than trusting the code review that added it.
 *
 * <p>Driven through {@code MockMvc} from two threads, not by calling the (package-private)
 * application services directly — this module publishes no {@code api/} surface for another test
 * package to reach, and HTTP is exactly the boundary a real concurrent caller would race across.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("purchasing concurrency")
class PurchasingConcurrencyIT extends AbstractIntegrationTest {

    private static final String PURCHASE_ORDERS = "/api/v1/purchase-orders";
    private static final String GOODS_RECEIPTS = "/api/v1/goods-receipts";
    private static final String SUPPLIER_INVOICES = "/api/v1/supplier-invoices";
    private static final String SUPPLIER_PAYMENTS = "/api/v1/supplier-payments";
    private static final String DIRECT_PURCHASES = "/api/v1/direct-purchases";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;
    @Autowired
    private DataSource dataSource;

    private String bearer;
    private UUID organization;
    private UUID branch;
    private UUID warehouse;
    private UUID baseUom;
    private UUID caseUom;
    private UUID product;
    private UUID supplier;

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
                INSERT INTO catalog.uom (code, name) VALUES (?, 'Piece') RETURNING id
                """, UUID.class, unique("PC"));

        caseUom = jdbc.queryForObject("""
                INSERT INTO catalog.uom (code, name) VALUES (?, 'Case of 12') RETURNING id
                """, UUID.class, unique("CS"));

        product = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id)
                VALUES (?, ?, 'Ghee 1kg', ?) RETURNING id
                """, UUID.class, organization, unique("GHE"), baseUom);

        jdbc.update("""
                INSERT INTO catalog.uom_conversion (product_id, from_uom_id, to_uom_id, factor)
                VALUES (?, ?, ?, 12)
                """, product, caseUom, baseUom);

        supplier = jdbc.queryForObject("""
                INSERT INTO supplier.supplier (organization_id, code, name) VALUES (?, ?, 'Dairy Supplier')
                RETURNING id
                """, UUID.class, organization, unique("SUP"));

        account("1300", "Inventory", "ASSET", "DEBIT", "INVENTORY");
        account("2050", "GRNI", "LIABILITY", "CREDIT", "GRNI");
        account("2000", "Accounts Payable", "LIABILITY", "CREDIT", "AP_CONTROL");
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
     *  closes the race, not re-testing idempotency replay (that's {@code PurchasingApiIT}'s job). */
    private String key() {
        return UUID.randomUUID().toString();
    }

    @Test
    @DisplayName("two concurrent receipts each requesting a PO line's full remaining capacity: "
            + "exactly one succeeds, the loser gets OVER_RECEIPT, received quantity never exceeds ordered")
    void concurrentOverReceiptIsRacedNotDoubleApplied() throws Exception {
        // Ordered 1.25 cases (15 base units) so the winner's 1-case receipt leaves the PO
        // PARTIALLY_RECEIVED, not fully RECEIVED — the loser must be refused for exceeding the
        // line's *remaining* capacity (OVER_RECEIPT), not because the order stopped being
        // receivable at all (which a 1-for-1 race on an exactly-matching order would instead prove).
        MvcResult orderResult = postJson(PURCHASE_ORDERS, key(), """
                {"organizationId":"%s","branchId":"%s","supplierId":"%s",
                 "occurredAt":"2026-09-20T10:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":1.25,"unitCost":120.0000}]}
                """.formatted(organization, branch, supplier, product, caseUom));
        assertThat(orderResult.getResponse().getStatus()).isEqualTo(201);
        JsonNode order = body(orderResult);
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());

        assertThat(perform(post(PURCHASE_ORDERS + "/" + orderId + "/approve")
                        .header("Idempotency-Key", key())).andReturn().getResponse().getStatus())
                .isEqualTo(200);

        String receiveBody = """
                {"purchaseOrderId":"%s","warehouseId":"%s","occurredAt":"2026-09-20T11:00:00Z",
                 "lines":[{"purchaseOrderLineId":"%s","uomId":"%s","quantity":1,"unitCost":120.0000}]}
                """.formatted(orderId, warehouse, lineId, caseUom);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Callable<MvcResult> attempt = () -> {
                ready.countDown();
                go.await();
                return postJson(GOODS_RECEIPTS, key(), receiveBody);
            };
            Future<MvcResult> a = pool.submit(attempt);
            Future<MvcResult> b = pool.submit(attempt);
            ready.await();
            go.countDown();

            List<MvcResult> results = List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS));
            long successes = results.stream().filter(r -> r.getResponse().getStatus() == 201).count();
            long overReceipts = results.stream().filter(r -> r.getResponse().getStatus() == 409).count();

            assertThat(successes).isEqualTo(1);
            assertThat(overReceipts).isEqualTo(1);
            for (MvcResult result : results) {
                if (result.getResponse().getStatus() == 409) {
                    assertThat(body(result).get("code").stringValue()).isEqualTo("PURCHASING.OVER_RECEIPT");
                }
            }

            assertThat(jdbc.queryForObject(
                    "select received_quantity from purchasing.purchase_order_line where id = ?",
                    BigDecimal.class, lineId)).isEqualByComparingTo("12");
            assertThat(jdbc.queryForObject(
                    "select count(*) from purchasing.goods_receipt where purchase_order_id = ?",
                    Integer.class, orderId)).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("two concurrent invoices each billing a GRN line's full quantity: exactly one "
            + "succeeds, the loser gets INVOICE_EXCEEDS_RECEIPT, billed quantity never exceeds received")
    void concurrentInvoiceDoubleBillingIsRacedNotDoubleApplied() throws Exception {
        MvcResult orderResult = postJson(PURCHASE_ORDERS, key(), """
                {"organizationId":"%s","branchId":"%s","supplierId":"%s",
                 "occurredAt":"2026-09-20T10:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":2,"unitCost":120.0000}]}
                """.formatted(organization, branch, supplier, product, caseUom));
        JsonNode order = body(orderResult);
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());
        perform(post(PURCHASE_ORDERS + "/" + orderId + "/approve").header("Idempotency-Key", key()));

        MvcResult receiptResult = postJson(GOODS_RECEIPTS, key(), """
                {"purchaseOrderId":"%s","warehouseId":"%s","occurredAt":"2026-09-20T11:00:00Z",
                 "lines":[{"purchaseOrderLineId":"%s","uomId":"%s","quantity":2,"unitCost":120.0000}]}
                """.formatted(orderId, warehouse, lineId, caseUom));
        assertThat(receiptResult.getResponse().getStatus()).isEqualTo(201);
        UUID grnLineId = UUID.fromString(body(receiptResult).get("lines").get(0).get("id").stringValue());

        String invoiceBody = """
                {"organizationId":"%s","branchId":"%s","supplierId":"%s","supplierInvoiceNo":"%s",
                 "invoiceDate":"2026-09-21","dueDate":"2026-10-21","occurredAt":"2026-09-21T09:00:00Z",
                 "lines":[{"goodsReceiptLineId":"%s","quantity":24,"unitCost":10.0000}]}
                """.formatted(organization, branch, supplier, unique("BILL"), grnLineId);
        // Two distinct supplierInvoiceNo values — the point is the GRN-line lock, not the
        // unrelated (supplier_id, supplier_invoice_no) unique constraint.
        String invoiceBodyA = invoiceBody;
        String invoiceBodyB = """
                {"organizationId":"%s","branchId":"%s","supplierId":"%s","supplierInvoiceNo":"%s",
                 "invoiceDate":"2026-09-21","dueDate":"2026-10-21","occurredAt":"2026-09-21T09:00:00Z",
                 "lines":[{"goodsReceiptLineId":"%s","quantity":24,"unitCost":10.0000}]}
                """.formatted(organization, branch, supplier, unique("BILL"), grnLineId);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Callable<MvcResult> attemptA = () -> {
                ready.countDown();
                go.await();
                return postJson(SUPPLIER_INVOICES, key(), invoiceBodyA);
            };
            Callable<MvcResult> attemptB = () -> {
                ready.countDown();
                go.await();
                return postJson(SUPPLIER_INVOICES, key(), invoiceBodyB);
            };
            Future<MvcResult> a = pool.submit(attemptA);
            Future<MvcResult> b = pool.submit(attemptB);
            ready.await();
            go.countDown();

            List<MvcResult> results = List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS));
            long successes = results.stream().filter(r -> r.getResponse().getStatus() == 201).count();
            long exceedsReceipt = results.stream().filter(r -> r.getResponse().getStatus() == 409).count();

            assertThat(successes).isEqualTo(1);
            assertThat(exceedsReceipt).isEqualTo(1);
            for (MvcResult result : results) {
                if (result.getResponse().getStatus() == 409) {
                    assertThat(body(result).get("code").stringValue())
                            .isEqualTo("PURCHASING.INVOICE_EXCEEDS_RECEIPT");
                }
            }

            assertThat(jdbc.queryForObject(
                    "select coalesce(sum(quantity), 0) from purchasing.supplier_invoice_line "
                            + "where goods_receipt_line_id = ?",
                    BigDecimal.class, grnLineId)).isEqualByComparingTo("24");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("a cancel racing a receipt on the same PO: exactly one wins, and the final state is "
            + "never a contradiction — a cancelled order with stock received, or a received order "
            + "that's also cancelled. Both go through PurchaseOrderRepository.findForUpdate's single "
            + "row lock, so whichever commits first determines the other's outcome.")
    void concurrentCancelRacingReceiptNeverLeavesAContradiction() throws Exception {
        MvcResult orderResult = postJson(PURCHASE_ORDERS, key(), """
                {"organizationId":"%s","branchId":"%s","supplierId":"%s",
                 "occurredAt":"2026-09-20T10:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":1,"unitCost":120.0000}]}
                """.formatted(organization, branch, supplier, product, caseUom));
        JsonNode order = body(orderResult);
        UUID orderId = UUID.fromString(order.get("id").stringValue());
        UUID lineId = UUID.fromString(order.get("lines").get(0).get("id").stringValue());
        perform(post(PURCHASE_ORDERS + "/" + orderId + "/approve").header("Idempotency-Key", key()));

        String receiveBody = """
                {"purchaseOrderId":"%s","warehouseId":"%s","occurredAt":"2026-09-20T11:00:00Z",
                 "lines":[{"purchaseOrderLineId":"%s","uomId":"%s","quantity":1,"unitCost":120.0000}]}
                """.formatted(orderId, warehouse, lineId, caseUom);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Callable<MvcResult> cancelAttempt = () -> {
                ready.countDown();
                go.await();
                return perform(post(PURCHASE_ORDERS + "/" + orderId + "/cancel")
                                .header("Idempotency-Key", key()))
                        .andReturn();
            };
            Callable<MvcResult> receiveAttempt = () -> {
                ready.countDown();
                go.await();
                return postJson(GOODS_RECEIPTS, key(), receiveBody);
            };
            Future<MvcResult> cancel = pool.submit(cancelAttempt);
            Future<MvcResult> receive = pool.submit(receiveAttempt);
            ready.await();
            go.countDown();

            MvcResult cancelResult = cancel.get(10, TimeUnit.SECONDS);
            MvcResult receiveResult = receive.get(10, TimeUnit.SECONDS);

            boolean cancelSucceeded = cancelResult.getResponse().getStatus() == 200;
            boolean receiveSucceeded = receiveResult.getResponse().getStatus() == 201;
            // Never both, and never neither — the lock serializes them, it doesn't let both fail.
            assertThat(cancelSucceeded ^ receiveSucceeded)
                    .as("cancel=%s receive=%s", cancelResult.getResponse().getStatus(),
                            receiveResult.getResponse().getStatus())
                    .isTrue();

            String finalStatus = jdbc.queryForObject(
                    "select status from purchasing.purchase_order where id = ?", String.class, orderId);
            BigDecimal receivedQuantity = jdbc.queryForObject(
                    "select received_quantity from purchasing.purchase_order_line where id = ?",
                    BigDecimal.class, lineId);

            if (cancelSucceeded) {
                assertThat(finalStatus).isEqualTo("CANCELLED");
                assertThat(receivedQuantity).isEqualByComparingTo("0");
                assertThat(body(receiveResult).get("code").stringValue())
                        .isEqualTo("PURCHASING.PURCHASE_ORDER_NOT_APPROVED");
            } else {
                assertThat(finalStatus).isNotEqualTo("CANCELLED");
                assertThat(receivedQuantity).isEqualByComparingTo("12");
                assertThat(body(cancelResult).get("code").stringValue())
                        .isEqualTo("PURCHASING.CANNOT_CANCEL_PARTIALLY_RECEIVED");
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("plan 13: two concurrent supplier payments each individually within a DirectPurchase's "
            + "remaining balance, but together exceeding it — exactly one succeeds, the loser gets "
            + "ALLOCATION_EXCEEDS_REMAINING_BALANCE. This asserts the OUTCOME, not the mechanism: two "
            + "payments for the same organization are already serialized earlier — by the "
            + "SUPPLIER_PAYMENT sequence row lock and the fiscal period lock in PostingServiceImpl — "
            + "before either reaches AllocationServiceImpl's own row lock on the invoice entry. Both "
            + "module-auditor and definition-of-done-auditor proved (by deleting that row lock and "
            + "re-running) that this test stays green without it; the row lock is real defense-in-depth "
            + "for a future caller that might not share this module's sequence/period locking, but no "
            + "test in this suite isolates it specifically")
    void concurrentPaymentsAgainstTheSameInvoiceAreRacedNotDoubleAllocated() throws Exception {
        MvcResult purchaseResult = postJson(DIRECT_PURCHASES, key(), """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","supplierId":"%s",
                 "occurredAt":"2026-09-20T10:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":1,"unitCost":1000.0000}]}
                """.formatted(organization, branch, warehouse, supplier, product, baseUom));
        assertThat(purchaseResult.getResponse().getStatus()).isEqualTo(201);
        UUID purchaseId = UUID.fromString(body(purchaseResult).get("id").stringValue());

        // 1000 owed; two payments of 700 each individually fit, but together would be 1400.
        String paymentBody = """
                {"organizationId":"%s","branchId":"%s","supplierId":"%s","amount":700.0000,
                 "paymentMethod":"CASH","occurredAt":"2026-09-21T09:00:00Z",
                 "paidDocumentType":"DIRECT_PURCHASE","paidDocumentId":"%s"}
                """.formatted(organization, branch, supplier, purchaseId);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Callable<MvcResult> attempt = () -> {
                ready.countDown();
                go.await();
                return postJson(SUPPLIER_PAYMENTS, key(), paymentBody);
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
                    "select count(*) from purchasing.supplier_payment where supplier_id = ?",
                    Integer.class, supplier)).isEqualTo(1);
            assertThat(jdbc.queryForObject(
                    "select count(*) from accounting.payment_allocation pa "
                            + "join accounting.journal_entry je on je.id = pa.invoice_journal_entry_id "
                            + "where je.source_doc_id = ?",
                    Integer.class, purchaseId)).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    // ---------------------------------------------------------------- cross-module deadlock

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

    @Test
    @DisplayName("a direct purchase with unsorted lines does not deadlock against a concurrent "
            + "sales-order confirm on the same two products — module-auditor/definition-of-done-"
            + "auditor, sixth pass, live (deterministic blocker-connection reproduction): "
            + "DirectPurchaseService posted stock in request order while SalesOrderService.confirm "
            + "locks in (productId, batchId) order; a purchase listing [hi, lo] racing a confirm of "
            + "[lo, hi] deadlocked before the fix in StockLedger.post's ordering convention")
    void directPurchaseWithUnsortedLinesDoesNotDeadlockAgainstSalesConfirm() throws Exception {
        UUID other = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id)
                VALUES (?, ?, 'Butter 500g', ?) RETURNING id
                """, UUID.class, organization, unique("BUT"), baseUom);
        UUID lo = product.compareTo(other) < 0 ? product : other;
        UUID hi = product.compareTo(other) < 0 ? other : product;

        UUID customer = jdbc.queryForObject("""
                INSERT INTO customer.customer (organization_id, code, name) VALUES (?, ?, 'Shop')
                RETURNING id
                """, UUID.class, organization, unique("CU"));
        jdbc.update("""
                INSERT INTO inventory.stock_balance (warehouse_id, product_id, quantity_on_hand, avg_unit_cost)
                VALUES (?, ?, 1000, 50.0000)
                """, warehouse, lo);
        jdbc.update("""
                INSERT INTO inventory.stock_balance (warehouse_id, product_id, quantity_on_hand, avg_unit_cost)
                VALUES (?, ?, 1000, 50.0000)
                """, warehouse, hi);

        MvcResult orderResult = postJson("/api/v1/sales-orders", key(), """
                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                 "occurredAt":"2026-09-22T09:00:00Z",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":5,"unitPrice":70.0000},
                          {"productId":"%s","uomId":"%s","quantity":5,"unitPrice":70.0000}]}
                """.formatted(organization, branch, warehouse, customer, lo, baseUom, hi, baseUom));
        assertThat(orderResult.getResponse().getStatus()).isEqualTo(201);
        UUID orderId = UUID.fromString(body(orderResult).get("id").stringValue());

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try (Connection blocker = dataSource.getConnection()) {
            blocker.setAutoCommit(false);
            try (PreparedStatement ps = blocker.prepareStatement(
                    "select 1 from inventory.stock_balance where warehouse_id = ? and product_id = ? for update")) {
                ps.setObject(1, warehouse);
                ps.setObject(2, lo);
                ps.executeQuery();
            }
            Future<MvcResult> confirm = pool.submit(() ->
                    postJson("/api/v1/sales-orders/" + orderId + "/confirm", key(), "{}"));
            awaitWaiters(1); // confirm locks in (lo, hi) order, waits on lo
            Future<MvcResult> purchase = pool.submit(() -> postJson(DIRECT_PURCHASES, key(), """
                    {"organizationId":"%s","branchId":"%s","warehouseId":"%s","supplierId":"%s",
                     "occurredAt":"2026-09-20T10:00:00Z",
                     "lines":[{"productId":"%s","uomId":"%s","quantity":3,"unitCost":50.0000},
                              {"productId":"%s","uomId":"%s","quantity":3,"unitCost":50.0000}]}
                    """.formatted(organization, branch, warehouse, supplier, hi, baseUom, lo, baseUom)));
            awaitWaiters(2); // purchase now sorts (lo, hi) too: locks lo, waits on lo — same queue
            blocker.rollback();

            MvcResult c = confirm.get(20, TimeUnit.SECONDS);
            MvcResult p = purchase.get(20, TimeUnit.SECONDS);
            assertThat(c.getResponse().getStatus()).as("confirm: " + describe(c)).isEqualTo(200);
            assertThat(p.getResponse().getStatus()).as("direct purchase: " + describe(p)).isEqualTo(201);
        } finally {
            pool.shutdownNow();
        }
    }

    private String describe(MvcResult r) throws Exception {
        return r.getResponse().getStatus() + " " + r.getResponse().getContentAsString();
    }
}
