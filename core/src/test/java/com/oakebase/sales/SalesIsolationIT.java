package com.oakebase.sales;

import com.jayway.jsonpath.JsonPath;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import com.oakebase.support.UniqueCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.sql.Connection;
import java.sql.Statement;
import java.util.UUID;
import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/**
 * Test 6: a caller scoped to one organization/warehouse cannot reach another's sales documents by
 * direct id. Every other {@code sales} integration test runs as {@code SUPER_ADMIN}
 * (module-auditor/definition-of-done-auditor, 2026-09-22: "the module's entire authorization
 * surface is unasserted") — this file is what closes that gap. Conventions and structure mirror
 * {@code purchasing.PurchasingIsolationIT} exactly, adapted for {@code sales}' own document set and
 * permission shape ({@code SalesPermission.SELL}/{@code RECEIVE}/{@code MANAGE_TEMPLATES} standing
 * in for {@code PurchasingPermission.RECEIVE}/{@code DIRECT_PURCHASE}/{@code PAY}).
 *
 * <p>{@code SalesOrder}/{@code Delivery}/{@code SalesInvoice}/{@code CustomerReceipt}/
 * {@code RecurringOrderTemplate} are all read at {@code ORGANIZATION} scope (every
 * {@code requireReadVisible}/{@code requireReadable}/{@code requireRead} in the module checks
 * {@code SalesPermission.READ} at {@code ScopeRef.organization(...)}, never at warehouse scope) —
 * only the write actions themselves (creating/confirming/delivering, {@code SELL}; receipts,
 * {@code RECEIVE}; templates, {@code MANAGE_TEMPLATES}) are scoped narrower. This mirrors
 * {@code purchasing}'s own documented shape (its own class javadoc says the identical thing for
 * {@code PurchaseOrder}/{@code SupplierInvoice}/{@code SupplierPayment}).
 */
@DisplayName("sales isolation")
@AutoConfigureMockMvc
class SalesIsolationIT extends AbstractIntegrationTest {

    private static final String SALES_ORDERS = "/api/v1/sales-orders";
    private static final String DELIVERIES = "/api/v1/deliveries";
    private static final String SALES_INVOICES = "/api/v1/sales-invoices";
    private static final String CUSTOMER_RECEIPTS = "/api/v1/customer-receipts";
    private static final String RECURRING_ORDER_TEMPLATES = "/api/v1/recurring-order-templates";
    private static final String QUICK_SALE = "/api/v1/sales-orders/quick-sale";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private DataSource dataSource;

    private UUID organizationA;
    private UUID organizationB;
    private UUID branchA;
    private UUID warehouseA;
    private UUID warehouseAOther;
    private UUID customerA;
    private UUID product;
    private UUID baseUom;

    /** Holds every SALES permission, but only at organizationA / warehouseA. */
    private String staffAtA;

    private static String unique(String prefix) {
        return UniqueCode.of(prefix);
    }

    @BeforeEach
    void seed() {
        organizationA = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Org A') RETURNING id
                """, UUID.class, unique("OA"));
        organizationB = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'Org B') RETURNING id
                """, UUID.class, unique("OB"));

        branchA = jdbc.queryForObject("""
                INSERT INTO organization.branch (organization_id, code, name) VALUES (?, ?, 'HQ')
                RETURNING id
                """, UUID.class, organizationA, unique("BR"));

        warehouseA = warehouseIn(organizationA);
        warehouseAOther = warehouseIn(organizationA);

        baseUom = jdbc.queryForObject("""
                INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre') RETURNING id
                """, UUID.class, unique("L"));
        product = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id)
                VALUES (?, ?, 'Milk', ?) RETURNING id
                """, UUID.class, organizationA, unique("MILK"), baseUom);

        jdbc.update("""
                INSERT INTO inventory.stock_balance (warehouse_id, product_id, quantity_on_hand, avg_unit_cost)
                VALUES (?, ?, 1000, 50.0000)
                """, warehouseA, product);
        jdbc.update("""
                INSERT INTO inventory.stock_balance (warehouse_id, product_id, quantity_on_hand, avg_unit_cost)
                VALUES (?, ?, 1000, 50.0000)
                """, warehouseAOther, product);

        customerA = jdbc.queryForObject("""
                INSERT INTO customer.customer (organization_id, code, name) VALUES (?, ?, 'Shop A')
                RETURNING id
                """, UUID.class, organizationA, unique("CUST"));

        account(organizationA, "5000", "COGS", "EXPENSE", "DEBIT", "COGS");
        account(organizationA, "1300", "Inventory", "ASSET", "DEBIT", "INVENTORY");
        account(organizationA, "1100", "Accounts Receivable", "ASSET", "DEBIT", "AR_CONTROL");
        account(organizationA, "4000", "Sales Revenue", "INCOME", "CREDIT", "SALES_REVENUE");
        account(organizationA, "1010", "Cash", "ASSET", "DEBIT", "CASH");

        UUID fiscalYear = jdbc.queryForObject("""
                INSERT INTO accounting.fiscal_year (organization_id, label, starts_on, ends_on)
                VALUES (?, '2026-2027', DATE '2026-07-01', DATE '2027-06-30') RETURNING id
                """, UUID.class, organizationA);
        jdbc.update("""
                INSERT INTO accounting.fiscal_period (fiscal_year_id, period_no, starts_on, ends_on)
                VALUES (?, 1, DATE '2026-07-01', DATE '2027-06-30')
                """, fiscalYear);

        UUID account = TestIdentities.account(jdbc, "staff", organizationA);
        // Deliberately does NOT include SELL — an ORGANIZATION-scoped assignment implies every
        // warehouse beneath it (spec §12.1), so granting it here would defeat the whole point of
        // the narrower, warehouse-scoped role below (mirrors PurchasingIsolationIT's own split).
        UUID role = TestIdentities.role(jdbc, "SAL", "Sales Staff", organizationA,
                "SALES.READ", "SALES.MANAGE", "SALES.RECEIVE", "SALES.MANAGE_TEMPLATES");
        TestIdentities.assign(jdbc, account, role, "ORGANIZATION", organizationA);
        UUID warehouseRole = TestIdentities.role(jdbc, "SALW", "Sales Warehouse Staff", organizationA,
                "SALES.READ", "SALES.SELL");
        TestIdentities.assign(jdbc, account, warehouseRole, "WAREHOUSE", warehouseA);

        staffAtA = "Bearer " + tokens.issue(PrincipalType.STAFF, account);
    }

    private UUID warehouseIn(UUID organizationId) {
        return jdbc.queryForObject("""
                INSERT INTO organization.warehouse (organization_id, code, name)
                VALUES (?, ?, 'Store') RETURNING id
                """, UUID.class, organizationId, unique("WH"));
    }

    private void account(UUID organizationId, String code, String name, String type, String normal,
                        String role) {
        jdbc.update("""
                INSERT INTO accounting.account
                    (organization_id, code, name, account_type, normal_balance, role)
                VALUES (?, ?, ?, ?, ?, ?)
                """, organizationId, code, name, type, normal, role);
    }

    private ResultActions asStaff(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, staffAtA));
    }

    private String key() {
        return UUID.randomUUID().toString();
    }

    private UUID createAndConfirmOrder(UUID organizationId, UUID branchId, UUID warehouseId,
                                       UUID customerId) throws Exception {
        MvcResult result = asStaff(post(SALES_ORDERS)
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                                 "occurredAt":"2026-09-22T09:00:00Z",
                                 "lines":[{"productId":"%s","uomId":"%s","quantity":5,"unitPrice":70.0000}]}
                                """.formatted(organizationId, branchId, warehouseId, customerId,
                                product, baseUom)))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        UUID orderId = UUID.fromString(JsonPath.read(result.getResponse().getContentAsString(), "$.id"));
        asStaff(post(SALES_ORDERS + "/" + orderId + "/confirm").header("Idempotency-Key", key()));
        return orderId;
    }

    // ---------------------------------------------------------------- organization scope

    @Test
    @DisplayName("reading a sales order in another organization by direct id is 404, not 403")
    void cannotReadAnotherOrganizationsSalesOrder() throws Exception {
        UUID foreignOrder = jdbc.queryForObject("""
                INSERT INTO sales.sales_order (organization_id, branch_id, warehouse_id, customer_id, order_no, occurred_at)
                VALUES (?, ?, ?, ?, ?, now()) RETURNING id
                """, UUID.class, organizationB, foreignBranch(), foreignWarehouse(), foreignCustomer(), unique("SO"));

        asStaff(get(SALES_ORDERS + "/" + foreignOrder)).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("an out-of-organization sales order and a nonexistent one return the identical error code")
    void outOfOrgAndNonexistentOrderAreIndistinguishable() throws Exception {
        UUID foreignOrder = jdbc.queryForObject("""
                INSERT INTO sales.sales_order (organization_id, branch_id, warehouse_id, customer_id, order_no, occurred_at)
                VALUES (?, ?, ?, ?, ?, now()) RETURNING id
                """, UUID.class, organizationB, foreignBranch(), foreignWarehouse(), foreignCustomer(), unique("SO2"));

        String outOfOrg = asStaff(get(SALES_ORDERS + "/" + foreignOrder))
                .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
        String nonexistent = asStaff(get(SALES_ORDERS + "/" + UUID.randomUUID()))
                .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();

        assertThat(JsonPath.<String>read(outOfOrg, "$.code"))
                .as("a matching status with a differing code would still be an existence oracle")
                .isEqualTo(JsonPath.read(nonexistent, "$.code"))
                .isEqualTo("SALES.SALES_ORDER_NOT_FOUND");
    }

    @Test
    @DisplayName("an out-of-organization delivery and a nonexistent one return the identical error code")
    void cannotReadAnotherOrganizationsDelivery() throws Exception {
        UUID foreignOrder = jdbc.queryForObject("""
                INSERT INTO sales.sales_order (organization_id, branch_id, warehouse_id, customer_id, order_no, occurred_at)
                VALUES (?, ?, ?, ?, ?, now()) RETURNING id
                """, UUID.class, organizationB, foreignBranch(), foreignWarehouse(), foreignCustomer(), unique("SO3"));
        UUID foreignDelivery = jdbc.queryForObject("""
                INSERT INTO sales.delivery
                    (organization_id, branch_id, warehouse_id, customer_id, sales_order_id, delivery_no, occurred_at)
                VALUES (?, ?, ?, ?, ?, ?, now()) RETURNING id
                """, UUID.class, organizationB, foreignBranch(), foreignWarehouse(), foreignCustomer(),
                foreignOrder, unique("DLV"));

        String outOfOrg = asStaff(get(DELIVERIES + "/" + foreignDelivery))
                .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
        String nonexistent = asStaff(get(DELIVERIES + "/" + UUID.randomUUID()))
                .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<String>read(outOfOrg, "$.code"))
                .as("a matching status with a differing code would still be an existence oracle")
                .isEqualTo(JsonPath.read(nonexistent, "$.code"))
                .isEqualTo("SALES.DELIVERY_NOT_FOUND");
    }

    @Test
    @DisplayName("an out-of-organization sales invoice and a nonexistent one return the identical error code")
    void cannotReadAnotherOrganizationsSalesInvoice() throws Exception {
        UUID foreignInvoice = jdbc.queryForObject("""
                INSERT INTO sales.sales_invoice (organization_id, branch_id, customer_id, invoice_no, occurred_at)
                VALUES (?, ?, ?, ?, now()) RETURNING id
                """, UUID.class, organizationB, foreignBranch(), foreignCustomer(), unique("SINV"));

        String outOfOrg = asStaff(get(SALES_INVOICES + "/" + foreignInvoice))
                .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
        String nonexistent = asStaff(get(SALES_INVOICES + "/" + UUID.randomUUID()))
                .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<String>read(outOfOrg, "$.code"))
                .as("a matching status with a differing code would still be an existence oracle")
                .isEqualTo(JsonPath.read(nonexistent, "$.code"))
                .isEqualTo("SALES.SALES_INVOICE_NOT_FOUND");
    }

    @Test
    @DisplayName("an out-of-organization customer receipt and a nonexistent one return the identical error code")
    void cannotReadAnotherOrganizationsCustomerReceipt() throws Exception {
        UUID foreignReceipt = jdbc.queryForObject("""
                INSERT INTO sales.customer_receipt
                    (organization_id, branch_id, customer_id, receipt_no, amount, payment_method, occurred_at)
                VALUES (?, ?, ?, ?, 100, 'CASH', now()) RETURNING id
                """, UUID.class, organizationB, foreignBranch(), foreignCustomer(), unique("RCT"));

        String outOfOrg = asStaff(get(CUSTOMER_RECEIPTS + "/" + foreignReceipt))
                .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
        String nonexistent = asStaff(get(CUSTOMER_RECEIPTS + "/" + UUID.randomUUID()))
                .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<String>read(outOfOrg, "$.code"))
                .as("a matching status with a differing code would still be an existence oracle")
                .isEqualTo(JsonPath.read(nonexistent, "$.code"))
                .isEqualTo("SALES.CUSTOMER_RECEIPT_NOT_FOUND");
    }

    @Test
    @DisplayName("an out-of-organization recurring order template and a nonexistent one return the identical error code")
    void cannotReadAnotherOrganizationsTemplate() throws Exception {
        UUID foreignTemplate = jdbc.queryForObject("""
                INSERT INTO sales.recurring_order_template
                    (organization_id, branch_id, warehouse_id, customer_id, starts_on)
                VALUES (?, ?, ?, ?, DATE '2026-01-01') RETURNING id
                """, UUID.class, organizationB, foreignBranch(), foreignWarehouse(), foreignCustomer());
        jdbc.update("""
                INSERT INTO sales.recurring_order_template_slot (template_id, position, kind, product_id, uom_id, quantity)
                VALUES (?, 0, 'DAILY', ?, ?, 5)
                """, foreignTemplate, foreignProduct(), baseUom);

        String outOfOrg = asStaff(get(RECURRING_ORDER_TEMPLATES + "/" + foreignTemplate))
                .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
        String nonexistent = asStaff(get(RECURRING_ORDER_TEMPLATES + "/" + UUID.randomUUID()))
                .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<String>read(outOfOrg, "$.code"))
                .as("a matching status with a differing code would still be an existence oracle")
                .isEqualTo(JsonPath.read(nonexistent, "$.code"));

        // Preparing a draft from it is the same 404, and makes nothing (plan 16).
        String prepared = asStaff(post(RECURRING_ORDER_TEMPLATES + "/due/drafts")
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"date":"2026-09-21","templateIds":["%s"]}""".formatted(foreignTemplate)))
                .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<String>read(prepared, "$.code")).isEqualTo(JsonPath.read(nonexistent, "$.code"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sales.sales_order WHERE source_template_id = ?",
                Long.class, foreignTemplate)).isZero();
        // And the other organization's due list reads as empty, not forbidden.
        asStaff(get(RECURRING_ORDER_TEMPLATES + "/due")
                .param("organizationId", organizationB.toString()).param("date", "2026-09-21"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    // ---------------------------------------------------------------- warehouse scope

    @Test
    @DisplayName("a caller who can see the order (via org READ) but holds no SELL at a specific other "
            + "warehouse is refused with an ordinary 403, not a silent no-op")
    void cannotSellIntoAnotherWarehouseWithoutSellPermission() throws Exception {
        MvcResult result = asStaff(post(SALES_ORDERS)
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                                 "occurredAt":"2026-09-22T09:00:00Z",
                                 "lines":[{"productId":"%s","uomId":"%s","quantity":5,"unitPrice":70.0000}]}
                                """.formatted(organizationA, branchA, warehouseAOther, customerA,
                                product, baseUom)))
                .andReturn();
        // staffAtA holds SALES.READ at the whole organization, which hierarchically covers
        // warehouseAOther too — the warehouse is genuinely visible. What's missing is SELL
        // specifically at that one warehouse.
        assertThat(result.getResponse().getStatus()).isEqualTo(403);
        assertThat(JsonPath.<String>read(result.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("COMMON.FORBIDDEN");
    }

    @Test
    @DisplayName("confirming an order at a warehouse the caller can see (org READ) but holds no SELL "
            + "at is refused with an ordinary 403 — module-auditor: this permission gate was never "
            + "exercised by any existing test")
    void confirmAnotherWarehousesOrderWithoutSellIsRefused() throws Exception {
        UUID orderId = jdbc.queryForObject("""
                INSERT INTO sales.sales_order
                    (organization_id, branch_id, warehouse_id, customer_id, order_no, status, occurred_at)
                VALUES (?, ?, ?, ?, ?, 'DRAFT', now()) RETURNING id
                """, UUID.class, organizationA, branchA, warehouseAOther, customerA, unique("SO4"));
        jdbc.update("""
                INSERT INTO sales.sales_order_line
                    (sales_order_id, line_no, product_id, uom_id, ordered_quantity, unit_price,
                     entered_quantity, entered_unit_price)
                VALUES (?, 1, ?, ?, 5, 70.0000, 5, 70.0000)
                """, orderId, product, baseUom);

        MvcResult result = asStaff(post(SALES_ORDERS + "/" + orderId + "/confirm")
                        .header("Idempotency-Key", key()))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(403);
        assertThat(JsonPath.<String>read(result.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("COMMON.FORBIDDEN");
    }

    @Test
    @DisplayName("billing against a delivery line from a warehouse the caller can see (org READ) but "
            + "holds no SELL at is refused with an ordinary 403 — module-auditor: this permission gate "
            + "was never exercised by any existing test")
    void invoiceAgainstAnotherWarehousesDeliveryWithoutSellIsRefused() throws Exception {
        UUID orderId = jdbc.queryForObject("""
                INSERT INTO sales.sales_order
                    (organization_id, branch_id, warehouse_id, customer_id, order_no, status, occurred_at)
                VALUES (?, ?, ?, ?, ?, 'CONFIRMED', now()) RETURNING id
                """, UUID.class, organizationA, branchA, warehouseAOther, customerA, unique("SO5"));
        UUID lineId = jdbc.queryForObject("""
                INSERT INTO sales.sales_order_line
                    (sales_order_id, line_no, product_id, uom_id, ordered_quantity, delivered_quantity, unit_price,
                     entered_quantity, entered_unit_price)
                VALUES (?, 1, ?, ?, 5, 5, 70.0000, 5, 70.0000) RETURNING id
                """, UUID.class, orderId, product, baseUom);
        UUID deliveryId = jdbc.queryForObject("""
                INSERT INTO sales.delivery
                    (organization_id, branch_id, warehouse_id, customer_id, sales_order_id, delivery_no, occurred_at)
                VALUES (?, ?, ?, ?, ?, ?, now()) RETURNING id
                """, UUID.class, organizationA, branchA, warehouseAOther, customerA, orderId, unique("DLV2"));
        UUID deliveryLineId = jdbc.queryForObject("""
                INSERT INTO sales.delivery_line
                    (delivery_id, sales_order_id, sales_order_line_id, line_no, product_id, uom_id,
                     quantity, unit_cost)
                VALUES (?, ?, ?, 1, ?, ?, 5, 50.0000) RETURNING id
                """, UUID.class, deliveryId, orderId, lineId, product, baseUom);

        MvcResult result = asStaff(post(SALES_INVOICES)
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"organizationId":"%s","branchId":"%s","customerId":"%s",
                                 "occurredAt":"2026-09-23T09:00:00Z",
                                 "lines":[{"deliveryLineId":"%s","quantity":5,"unitPrice":70.0000}]}
                                """.formatted(organizationA, branchA, customerA, deliveryLineId)))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(403);
        assertThat(JsonPath.<String>read(result.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("COMMON.FORBIDDEN");
    }

    @Test
    @DisplayName("closing a partially-delivered order releases its still-active reservation — "
            + "module-auditor: SalesOrderService.close has zero test coverage anywhere in the module")
    void closingAnOrderReleasesItsReservation() throws Exception {
        UUID orderId = createAndConfirmOrder(organizationA, branchA, warehouseA, customerA);
        String orderJson = asStaff(get(SALES_ORDERS + "/" + orderId)).andReturn()
                .getResponse().getContentAsString();
        UUID lineId = UUID.fromString(JsonPath.read(orderJson, "$.lines[0].id"));

        // Only 2 of the order line's 5 delivered — status moves to PARTIALLY_DELIVERED (close()'s
        // own precondition) and leaves a genuine leftover ACTIVE reservation for the remaining 3.
        MvcResult delivery = asStaff(post(DELIVERIES)
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"salesOrderId":"%s","occurredAt":"2026-09-22T14:00:00Z",
                                 "lines":[{"salesOrderLineId":"%s","quantity":2}]}
                                """.formatted(orderId, lineId)))
                .andReturn();
        assertThat(delivery.getResponse().getStatus()).isEqualTo(201);

        Integer activeBefore = jdbc.queryForObject("""
                select count(*) from inventory.stock_reservation
                where source_doc_type = 'SALES_ORDER' and source_doc_id = ? and status = 'ACTIVE'
                """, Integer.class, orderId);
        assertThat(activeBefore).isEqualTo(1);

        MvcResult result = asStaff(post(SALES_ORDERS + "/" + orderId + "/close")
                        .header("Idempotency-Key", key()))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);

        Integer activeAfter = jdbc.queryForObject("""
                select count(*) from inventory.stock_reservation
                where source_doc_type = 'SALES_ORDER' and source_doc_id = ? and status = 'ACTIVE'
                """, Integer.class, orderId);
        assertThat(activeAfter).isEqualTo(0);
    }

    @Test
    @DisplayName("a caller holding READ and SELL only at another warehouse cannot tell a real sales "
            + "order apart from a nonexistent one")
    void cannotDeliverFromAnotherWarehouse() throws Exception {
        UUID orderId = createAndConfirmOrder(organizationA, branchA, warehouseA, customerA);
        String orderJson = asStaff(get(SALES_ORDERS + "/" + orderId)).andReturn()
                .getResponse().getContentAsString();
        UUID lineId = UUID.fromString(JsonPath.read(orderJson, "$.lines[0].id"));

        UUID blindAccount = TestIdentities.account(jdbc, "blind", organizationA);
        UUID blindRole = TestIdentities.role(jdbc, "SALB", "Blind Sales Staff", organizationA,
                "SALES.READ", "SALES.SELL");
        // Scoped to the organization's *other* warehouse. A warehouse grant is enough to deliver at
        // that warehouse (core plan 19f.3), so doDeliver checks READ at the order's own warehouse
        // before anything else — and this account fails there, identically to an order that was
        // never created. WarehouseScopedReadIT covers the same account at the right warehouse.
        TestIdentities.assign(jdbc, blindAccount, blindRole, "WAREHOUSE", warehouseAOther);
        String blindBearer = "Bearer " + tokens.issue(PrincipalType.STAFF, blindAccount);

        MvcResult result = mvc.perform(post(DELIVERIES)
                        .header(HttpHeaders.AUTHORIZATION, blindBearer)
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"salesOrderId":"%s","occurredAt":"2026-09-22T14:00:00Z",
                                 "lines":[{"salesOrderLineId":"%s","quantity":5}]}
                                """.formatted(orderId, lineId)))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(404);
        assertThat(JsonPath.<String>read(result.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("SALES.SALES_ORDER_NOT_FOUND");
    }

    @Test
    @DisplayName("a sales order from another organization cannot be delivered against through the "
            + "caller's own warehouse, and the refusal doesn't reveal whether the order exists elsewhere")
    void crossOrganizationDeliverIsIndistinguishableFromNonexistent() throws Exception {
        UUID foreignOrder = jdbc.queryForObject("""
                INSERT INTO sales.sales_order
                    (organization_id, branch_id, warehouse_id, customer_id, order_no, status, occurred_at)
                VALUES (?, ?, ?, ?, ?, 'CONFIRMED', now()) RETURNING id
                """, UUID.class, organizationB, foreignBranch(), foreignWarehouse(), foreignCustomer(), unique("FSO"));
        UUID foreignLine = jdbc.queryForObject("""
                INSERT INTO sales.sales_order_line
                    (sales_order_id, line_no, product_id, uom_id, ordered_quantity, unit_price,
                     entered_quantity, entered_unit_price)
                VALUES (?, 1, ?, ?, 5, 70.0000, 5, 70.0000) RETURNING id
                """, UUID.class, foreignOrder, foreignProduct(), baseUom);

        String foreignAttempt = """
                {"salesOrderId":"%s","occurredAt":"2026-09-22T14:00:00Z",
                 "lines":[{"salesOrderLineId":"%s","quantity":5}]}
                """.formatted(foreignOrder, foreignLine);
        MvcResult foreignResult = asStaff(post(DELIVERIES)
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON).content(foreignAttempt))
                .andReturn();

        String nonexistentAttempt = """
                {"salesOrderId":"%s","occurredAt":"2026-09-22T14:00:00Z",
                 "lines":[{"salesOrderLineId":"%s","quantity":5}]}
                """.formatted(UUID.randomUUID(), UUID.randomUUID());
        MvcResult nonexistentResult = asStaff(post(DELIVERIES)
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON).content(nonexistentAttempt))
                .andReturn();

        assertThat(foreignResult.getResponse().getStatus()).isEqualTo(404);
        assertThat(nonexistentResult.getResponse().getStatus()).isEqualTo(404);
        assertThat(JsonPath.<String>read(foreignResult.getResponse().getContentAsString(), "$.code"))
                .as("a real order in another organization must return the identical code a "
                        + "nonexistent one does — otherwise the response itself is the oracle")
                .isEqualTo(JsonPath.read(nonexistentResult.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("SALES.SALES_ORDER_NOT_FOUND");
    }

    @Test
    @DisplayName("SALES.RECEIVE and SALES.SELL are genuinely separate — a caller holding only SELL "
            + "cannot record a customer receipt")
    void sellDoesNotImplyReceive() throws Exception {
        UUID sellOnlyAccount = TestIdentities.account(jdbc, "sellonly", organizationA);
        UUID sellOnlyRole = TestIdentities.role(jdbc, "SALS", "Sell Only", organizationA,
                "SALES.READ", "SALES.SELL");
        TestIdentities.assign(jdbc, sellOnlyAccount, sellOnlyRole, "ORGANIZATION", organizationA);
        String sellOnlyBearer = "Bearer " + tokens.issue(PrincipalType.STAFF, sellOnlyAccount);

        MvcResult result = mvc.perform(post(CUSTOMER_RECEIPTS)
                        .header(HttpHeaders.AUTHORIZATION, sellOnlyBearer)
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"organizationId":"%s","branchId":"%s","customerId":"%s","amount":100.0000,
                                 "paymentMethod":"CASH","occurredAt":"2026-09-25T09:00:00Z",
                                 "paidDocumentType":"SALES_INVOICE","paidDocumentId":"%s"}
                                """.formatted(organizationA, branchA, customerA, UUID.randomUUID())))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(403);
        assertThat(JsonPath.<String>read(result.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("COMMON.FORBIDDEN");
    }

    @Test
    @DisplayName("a caller holding SELL but not MANAGE_TEMPLATES cannot create a recurring order "
            + "template — module-auditor, second pass: this permission gate was never exercised")
    void sellDoesNotImplyManageTemplates() throws Exception {
        UUID sellOnlyAccount = TestIdentities.account(jdbc, "sellonly2", organizationA);
        UUID sellOnlyRole = TestIdentities.role(jdbc, "SALS2", "Sell Only 2", organizationA,
                "SALES.READ", "SALES.SELL");
        TestIdentities.assign(jdbc, sellOnlyAccount, sellOnlyRole, "ORGANIZATION", organizationA);
        String sellOnlyBearer = "Bearer " + tokens.issue(PrincipalType.STAFF, sellOnlyAccount);

        MvcResult result = mvc.perform(post(RECURRING_ORDER_TEMPLATES)
                        .header(HttpHeaders.AUTHORIZATION, sellOnlyBearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                                 "startsOn":"2026-09-21","slots":[{"kind":"WEEKDAY","weekday":1,
                                 "productId":"%s","uomId":"%s","quantity":5}]}
                                """.formatted(organizationA, branchA, warehouseA, customerA, product, baseUom)))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(403);
        assertThat(JsonPath.<String>read(result.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("COMMON.FORBIDDEN");
    }

    @Test
    @DisplayName("a caller holding READ but not MANAGE cannot cancel or close a sales order — "
            + "module-auditor, second pass: this permission gate was never exercised")
    void readDoesNotImplyManageForCancelOrClose() throws Exception {
        UUID orderId = createAndConfirmOrder(organizationA, branchA, warehouseA, customerA);

        UUID readOnlyAccount = TestIdentities.account(jdbc, "readonly", organizationA);
        UUID readOnlyRole = TestIdentities.role(jdbc, "SALR", "Read Only", organizationA, "SALES.READ");
        TestIdentities.assign(jdbc, readOnlyAccount, readOnlyRole, "ORGANIZATION", organizationA);
        String readOnlyBearer = "Bearer " + tokens.issue(PrincipalType.STAFF, readOnlyAccount);

        MvcResult cancelResult = mvc.perform(post(SALES_ORDERS + "/" + orderId + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, readOnlyBearer)
                        .header("Idempotency-Key", key()))
                .andReturn();
        assertThat(cancelResult.getResponse().getStatus()).isEqualTo(403);
        assertThat(JsonPath.<String>read(cancelResult.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("COMMON.FORBIDDEN");

        MvcResult closeResult = mvc.perform(post(SALES_ORDERS + "/" + orderId + "/close")
                        .header(HttpHeaders.AUTHORIZATION, readOnlyBearer)
                        .header("Idempotency-Key", key()))
                .andReturn();
        assertThat(closeResult.getResponse().getStatus()).isEqualTo(403);
        assertThat(JsonPath.<String>read(closeResult.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("COMMON.FORBIDDEN");
    }

    @Test
    @DisplayName("a caller who can see the delivery (org READ) but holds no SELL at its own "
            + "warehouse cannot reverse it — module-auditor, second pass: this permission gate was "
            + "never exercised")
    void cannotReverseWithoutSellAtTheDeliverysWarehouse() throws Exception {
        UUID orderId = createAndConfirmOrder(organizationA, branchA, warehouseA, customerA);
        String orderJson = asStaff(get(SALES_ORDERS + "/" + orderId)).andReturn()
                .getResponse().getContentAsString();
        UUID lineId = UUID.fromString(JsonPath.read(orderJson, "$.lines[0].id"));

        MvcResult delivery = asStaff(post(DELIVERIES)
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"salesOrderId":"%s","occurredAt":"2026-09-22T14:00:00Z",
                                 "lines":[{"salesOrderLineId":"%s","quantity":5}]}
                                """.formatted(orderId, lineId)))
                .andReturn();
        assertThat(delivery.getResponse().getStatus()).isEqualTo(201);
        UUID deliveryId = UUID.fromString(JsonPath.read(
                delivery.getResponse().getContentAsString(), "$.id"));

        // Org-level READ (the delivery is genuinely visible) but SELL only at the OTHER warehouse.
        UUID otherWarehouseSeller = TestIdentities.account(jdbc, "otherseller", organizationA);
        UUID readRole = TestIdentities.role(jdbc, "SALOR", "Read Org", organizationA, "SALES.READ");
        TestIdentities.assign(jdbc, otherWarehouseSeller, readRole, "ORGANIZATION", organizationA);
        UUID otherWarehouseRole = TestIdentities.role(jdbc, "SALOW", "Sell At Other Warehouse",
                organizationA, "SALES.SELL");
        TestIdentities.assign(jdbc, otherWarehouseSeller, otherWarehouseRole, "WAREHOUSE", warehouseAOther);
        String otherWarehouseBearer = "Bearer " + tokens.issue(PrincipalType.STAFF, otherWarehouseSeller);

        MvcResult reversal = mvc.perform(post(DELIVERIES + "/" + deliveryId + "/reverse")
                        .header(HttpHeaders.AUTHORIZATION, otherWarehouseBearer)
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"occurredAt":"2026-09-22T16:00:00Z"}
                                """))
                .andReturn();
        assertThat(reversal.getResponse().getStatus()).isEqualTo(403);
        assertThat(JsonPath.<String>read(reversal.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("COMMON.FORBIDDEN");
    }

    @Test
    @DisplayName("quick-sale: SELL alone is enough to sell with no payment; RECEIVE is separately "
            + "required the moment amountPaidNow is given — module-auditor, second pass: this "
            + "segregation was never exercised through the quick-sale path specifically")
    void quickSaleRequiresReceiveOnlyWhenPayingNow() throws Exception {
        UUID sellOnlyAccount = TestIdentities.account(jdbc, "quicksell", organizationA);
        UUID sellOnlyRole = TestIdentities.role(jdbc, "SALQ", "Quick Sell Only", organizationA,
                "SALES.READ", "SALES.SELL");
        TestIdentities.assign(jdbc, sellOnlyAccount, sellOnlyRole, "ORGANIZATION", organizationA);
        String sellOnlyBearer = "Bearer " + tokens.issue(PrincipalType.STAFF, sellOnlyAccount);

        MvcResult unpaid = mvc.perform(post(QUICK_SALE)
                        .header(HttpHeaders.AUTHORIZATION, sellOnlyBearer)
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                                 "occurredAt":"2026-09-22T14:00:00Z",
                                 "lines":[{"productId":"%s","uomId":"%s","quantity":2,"unitPrice":75.0000}]}
                                """.formatted(organizationA, branchA, warehouseA, customerA, product, baseUom)))
                .andReturn();
        assertThat(unpaid.getResponse().getStatus()).isEqualTo(201);

        MvcResult paid = mvc.perform(post(QUICK_SALE)
                        .header(HttpHeaders.AUTHORIZATION, sellOnlyBearer)
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                                 "occurredAt":"2026-09-22T14:00:00Z",
                                 "lines":[{"productId":"%s","uomId":"%s","quantity":2,"unitPrice":75.0000}],
                                 "amountPaidNow":150.0000,"paymentMethod":"CASH"}
                                """.formatted(organizationA, branchA, warehouseA, customerA, product, baseUom)))
                .andReturn();
        assertThat(paid.getResponse().getStatus()).isEqualTo(403);
        assertThat(JsonPath.<String>read(paid.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("COMMON.FORBIDDEN");
    }

    @Test
    @DisplayName("sanity: the staff account CAN operate within its own organization and warehouse")
    void staffCanOperateWithinItsOwnScope() throws Exception {
        UUID orderId = createAndConfirmOrder(organizationA, branchA, warehouseA, customerA);
        assertThat(asStaff(get(SALES_ORDERS + "/" + orderId)).andReturn().getResponse().getStatus())
                .isEqualTo(200);

        String orderJson = asStaff(get(SALES_ORDERS + "/" + orderId)).andReturn()
                .getResponse().getContentAsString();
        UUID lineId = UUID.fromString(JsonPath.read(orderJson, "$.lines[0].id"));

        MvcResult delivery = asStaff(post(DELIVERIES)
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"salesOrderId":"%s","occurredAt":"2026-09-22T14:00:00Z",
                                 "lines":[{"salesOrderLineId":"%s","quantity":5}]}
                                """.formatted(orderId, lineId)))
                .andReturn();
        assertThat(delivery.getResponse().getStatus()).isEqualTo(201);
    }

    @Test
    @DisplayName("the customer statement is scoped to the caller's own organization — a staff "
            + "account with no grant in the foreign organization is refused")
    void cannotReadAnotherOrganizationsCustomerStatement() throws Exception {
        MvcResult result = asStaff(get("/api/v1/customers/" + customerA + "/statement")
                        .param("organizationId", organizationB.toString()))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(403);
        assertThat(JsonPath.<String>read(result.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("COMMON.FORBIDDEN");
    }

    @Test
    @DisplayName("confirm, cancel and close on another organization's order are indistinguishable "
            + "from a nonexistent id — 404 with the same code, never a 403 that confirms it exists")
    void orderCommandsOnForeignOrderAreIndistinguishableFromNonexistent() throws Exception {
        UUID foreignOrder = jdbc.queryForObject("""
                INSERT INTO sales.sales_order
                    (organization_id, branch_id, warehouse_id, customer_id, order_no, status, occurred_at)
                VALUES (?, ?, ?, ?, ?, 'CONFIRMED', now()) RETURNING id
                """, UUID.class, organizationB, foreignBranch(), foreignWarehouse(), foreignCustomer(), unique("FSO"));

        for (String command : new String[] {"confirm", "cancel", "close"}) {
            MvcResult foreign = asStaff(post(SALES_ORDERS + "/" + foreignOrder + "/" + command)
                    .header("Idempotency-Key", key())).andReturn();
            MvcResult nonexistent = asStaff(post(SALES_ORDERS + "/" + UUID.randomUUID() + "/" + command)
                    .header("Idempotency-Key", key())).andReturn();

            assertThat(foreign.getResponse().getStatus()).as(command).isEqualTo(404);
            assertThat(nonexistent.getResponse().getStatus()).as(command).isEqualTo(404);
            assertThat(JsonPath.<String>read(foreign.getResponse().getContentAsString(), "$.code"))
                    .as(command)
                    .isEqualTo(JsonPath.read(nonexistent.getResponse().getContentAsString(), "$.code"))
                    .isEqualTo("SALES.SALES_ORDER_NOT_FOUND");
        }
        assertThat(jdbc.queryForObject("SELECT status FROM sales.sales_order WHERE id = ?",
                String.class, foreignOrder)).isEqualTo("CONFIRMED");
    }

    @Test
    @DisplayName("reversing another organization's delivery is indistinguishable from a nonexistent id")
    void reverseOnForeignDeliveryIsIndistinguishableFromNonexistent() throws Exception {
        UUID foreignBranch = foreignBranch();
        UUID foreignWarehouse = foreignWarehouse();
        UUID foreignCustomer = foreignCustomer();
        UUID foreignOrder = jdbc.queryForObject("""
                INSERT INTO sales.sales_order
                    (organization_id, branch_id, warehouse_id, customer_id, order_no, status, occurred_at)
                VALUES (?, ?, ?, ?, ?, 'DELIVERED', now()) RETURNING id
                """, UUID.class, organizationB, foreignBranch, foreignWarehouse, foreignCustomer, unique("FSO"));
        UUID foreignDelivery = jdbc.queryForObject("""
                INSERT INTO sales.delivery
                    (organization_id, branch_id, warehouse_id, customer_id, sales_order_id, delivery_no, occurred_at)
                VALUES (?, ?, ?, ?, ?, ?, now()) RETURNING id
                """, UUID.class, organizationB, foreignBranch, foreignWarehouse, foreignCustomer, foreignOrder,
                unique("FDLV"));
        String body = "{\"occurredAt\":\"2026-09-23T09:00:00Z\"}";

        MvcResult foreign = asStaff(post(DELIVERIES + "/" + foreignDelivery + "/reverse")
                .header("Idempotency-Key", key())
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
        MvcResult nonexistent = asStaff(post(DELIVERIES + "/" + UUID.randomUUID() + "/reverse")
                .header("Idempotency-Key", key())
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();

        assertThat(foreign.getResponse().getStatus()).isEqualTo(404);
        assertThat(nonexistent.getResponse().getStatus()).isEqualTo(404);
        assertThat(JsonPath.<String>read(foreign.getResponse().getContentAsString(), "$.code"))
                .isEqualTo(JsonPath.read(nonexistent.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("SALES.DELIVERY_NOT_FOUND");
    }

    @Test
    @DisplayName("quick-sale refuses a caller missing SELL, READ, or (when paying) RECEIVE before "
            + "touching any document counter — with the SO- counter row held by another transaction, "
            + "each refusal is an immediate 403, not a 503 after waiting out the lock")
    void quickSaleChecksEveryPermissionBeforeLockingCounters() throws Exception {
        String readOnly = bearerWith("SALR", "ORGANIZATION", organizationA, "SALES.READ");
        String sellWithoutRead = bearerWith("SALS", "WAREHOUSE", warehouseA, "SALES.SELL");
        String sellAndReadWithoutReceive = bearerWith("SALN", "ORGANIZATION", organizationA,
                "SALES.READ", "SALES.SELL");
        jdbc.update("""
                INSERT INTO platform.document_sequence (branch_id, series, prefix) VALUES (?, 'SALES_ORDER', 'SO-')
                ON CONFLICT DO NOTHING
                """, organizationA);

        try (Connection holder = dataSource.getConnection(); Statement statement = holder.createStatement()) {
            holder.setAutoCommit(false);
            statement.execute("SELECT 1 FROM platform.document_sequence WHERE branch_id = '"
                    + organizationA + "' AND series = 'SALES_ORDER' FOR UPDATE");

            assertForbidden(quickSaleAs(readOnly, false), "no SELL");
            assertForbidden(quickSaleAs(sellWithoutRead, false), "SELL but no organization READ");
            assertForbidden(quickSaleAs(sellAndReadWithoutReceive, true), "paying without RECEIVE");
            holder.rollback();
        }
    }

    private String bearerWith(String roleCode, String scopeType, UUID scopeId, String... permissions) {
        UUID account = TestIdentities.account(jdbc, roleCode.toLowerCase(), organizationA);
        UUID role = TestIdentities.role(jdbc, roleCode, roleCode, organizationA, permissions);
        TestIdentities.assign(jdbc, account, role, scopeType, scopeId);
        return "Bearer " + tokens.issue(PrincipalType.STAFF, account);
    }

    private MvcResult quickSaleAs(String bearer, boolean paying) throws Exception {
        String payment = paying ? ",\"amountPaidNow\":150.0000,\"paymentMethod\":\"CASH\"" : "";
        return mvc.perform(post(QUICK_SALE)
                        .header(HttpHeaders.AUTHORIZATION, bearer)
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","customerId":"%s",
                                 "occurredAt":"2026-09-22T14:00:00Z",
                                 "lines":[{"productId":"%s","uomId":"%s","quantity":2,"unitPrice":75.0000}]%s}
                                """.formatted(organizationA, branchA, warehouseA, customerA, product, baseUom,
                                payment)))
                .andReturn();
    }

    private static void assertForbidden(MvcResult result, String why) throws Exception {
        assertThat(result.getResponse().getStatus()).as(why).isEqualTo(403);
        assertThat(JsonPath.<String>read(result.getResponse().getContentAsString(), "$.code"))
                .as(why).isEqualTo("COMMON.FORBIDDEN");
    }

    // ---------------------------------------------------------------- helpers for foreign fixtures

    private UUID foreignBranch() {
        return jdbc.queryForObject("""
                INSERT INTO organization.branch (organization_id, code, name) VALUES (?, ?, 'HQ')
                RETURNING id
                """, UUID.class, organizationB, unique("FBR"));
    }

    private UUID foreignWarehouse() {
        return jdbc.queryForObject("""
                INSERT INTO organization.warehouse (organization_id, code, name) VALUES (?, ?, 'Store')
                RETURNING id
                """, UUID.class, organizationB, unique("FWH"));
    }

    private UUID foreignCustomer() {
        return jdbc.queryForObject("""
                INSERT INTO customer.customer (organization_id, code, name) VALUES (?, ?, 'Foreign Shop')
                RETURNING id
                """, UUID.class, organizationB, unique("FCUST"));
    }

    private UUID foreignProduct() {
        return jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id)
                VALUES (?, ?, 'Foreign Milk', ?) RETURNING id
                """, UUID.class, organizationB, unique("FMILK"), baseUom);
    }
}
