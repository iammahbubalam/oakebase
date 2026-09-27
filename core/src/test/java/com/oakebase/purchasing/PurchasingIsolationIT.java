package com.oakebase.purchasing;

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

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Test 6: a caller scoped to one organization/warehouse cannot reach another's purchasing documents
 * by direct id. Conventions as in {@code inventory.InventoryIsolationIT}.
 *
 * <p>{@code PurchaseOrder}/{@code SupplierInvoice}/{@code SupplierPayment} are read at
 * {@code ORGANIZATION} scope; {@code GoodsReceipt}/{@code DirectPurchase} are read at
 * {@code ORGANIZATION} scope too (only their {@code RECEIVE}/{@code DIRECT_PURCHASE} write actions
 * are {@code WAREHOUSE}-scoped — {@code PurchasingPermission}'s own javadoc). The
 * {@code crossOrganizationReceiveIsIndistinguishableFromNonexistent} test guards a real gap this
 * suite found and closed: {@code GoodsReceiptService.doReceive} originally checked the receiving
 * warehouse's organization match <em>before</em> confirming the caller could see the purchase order
 * at all, so a caller holding {@code RECEIVE} at their own warehouse could tell a real purchase
 * order in someone else's organization apart from a nonexistent one, by which of two different error
 * codes came back.
 */
@DisplayName("purchasing isolation")
@AutoConfigureMockMvc
class PurchasingIsolationIT extends AbstractIntegrationTest {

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

    private UUID organizationA;
    private UUID organizationB;
    private UUID branchA;
    private UUID warehouseA;
    private UUID warehouseAOther;
    private UUID warehouseB;
    private UUID supplierA;
    private UUID product;
    private UUID baseUom;

    /** Holds every PURCHASING permission, but only at organizationA / warehouseA. */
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
        warehouseB = warehouseIn(organizationB);

        baseUom = jdbc.queryForObject("""
                INSERT INTO catalog.uom (code, name) VALUES (?, 'Piece') RETURNING id
                """, UUID.class, unique("PC"));
        product = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id)
                VALUES (?, ?, 'Ghee', ?) RETURNING id
                """, UUID.class, organizationA, unique("GHE"), baseUom);

        supplierA = jdbc.queryForObject("""
                INSERT INTO supplier.supplier (organization_id, code, name) VALUES (?, ?, 'Supplier A')
                RETURNING id
                """, UUID.class, organizationA, unique("SUP"));

        account(organizationA, "1300", "Inventory", "ASSET", "DEBIT", "INVENTORY");
        account(organizationA, "2050", "GRNI", "LIABILITY", "CREDIT", "GRNI");
        account(organizationA, "2000", "Accounts Payable", "LIABILITY", "CREDIT", "AP_CONTROL");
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
        // Deliberately does NOT include RECEIVE/DIRECT_PURCHASE — an ORGANIZATION-scoped assignment
        // implies every warehouse beneath it (spec §12.1), so granting them here would defeat the
        // whole point of the narrower, warehouse-scoped role below.
        UUID role = TestIdentities.role(jdbc, "PUR", "Purchasing Staff", organizationA,
                "PURCHASING.READ", "PURCHASING.MANAGE", "PURCHASING.APPROVE",
                "PURCHASING.INVOICE", "PURCHASING.PAY");
        TestIdentities.assign(jdbc, account, role, "ORGANIZATION", organizationA);
        // A separate, narrower assignment: warehouse-scoped grants only cover warehouseA, never
        // warehouseAOther or warehouseB — the RECEIVE/DIRECT_PURCHASE tests below rely on this.
        UUID warehouseRole = TestIdentities.role(jdbc, "PURW", "Purchasing Warehouse Staff", organizationA,
                "PURCHASING.READ", "PURCHASING.RECEIVE", "PURCHASING.DIRECT_PURCHASE");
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

    private UUID createAndApproveOrder(UUID organizationId, UUID branchId, UUID supplierId) throws Exception {
        MvcResult result = asStaff(post(PURCHASE_ORDERS)
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"organizationId":"%s","branchId":"%s","supplierId":"%s",
                                 "occurredAt":"2026-09-20T10:00:00Z",
                                 "lines":[{"productId":"%s","uomId":"%s","quantity":1,"unitCost":100.0000}]}
                                """.formatted(organizationId, branchId, supplierId, product, baseUom)))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        UUID orderId = UUID.fromString(JsonPath.read(result.getResponse().getContentAsString(), "$.id"));
        asStaff(post(PURCHASE_ORDERS + "/" + orderId + "/approve").header("Idempotency-Key", key()));
        return orderId;
    }

    // ---------------------------------------------------------------- organization scope

    @Test
    @DisplayName("reading a purchase order in another organization by direct id is 404, not 403")
    void cannotReadAnotherOrganizationsPurchaseOrder() throws Exception {
        UUID foreignBranch = jdbc.queryForObject("""
                INSERT INTO organization.branch (organization_id, code, name) VALUES (?, ?, 'HQ')
                RETURNING id
                """, UUID.class, organizationB, unique("FBR"));
        UUID foreignSupplier = jdbc.queryForObject("""
                INSERT INTO supplier.supplier (organization_id, code, name) VALUES (?, ?, 'Foreign')
                RETURNING id
                """, UUID.class, organizationB, unique("FSUP"));
        UUID foreignOrder = jdbc.queryForObject("""
                INSERT INTO purchasing.purchase_order (organization_id, branch_id, supplier_id, po_no, occurred_at)
                VALUES (?, ?, ?, ?, now()) RETURNING id
                """, UUID.class, organizationB, foreignBranch, foreignSupplier, unique("PO"));

        asStaff(get(PURCHASE_ORDERS + "/" + foreignOrder)).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("an out-of-organization purchase order and a nonexistent one return the identical error code")
    void outOfOrgAndNonexistentOrderAreIndistinguishable() throws Exception {
        UUID foreignOrder = jdbc.queryForObject("""
                INSERT INTO purchasing.purchase_order (organization_id, branch_id, supplier_id, po_no, occurred_at)
                VALUES (?, ?, ?, ?, now()) RETURNING id
                """, UUID.class, organizationB,
                jdbc.queryForObject("""
                        INSERT INTO organization.branch (organization_id, code, name) VALUES (?, ?, 'HQ')
                        RETURNING id
                        """, UUID.class, organizationB, unique("FBR2")),
                jdbc.queryForObject("""
                        INSERT INTO supplier.supplier (organization_id, code, name) VALUES (?, ?, 'F')
                        RETURNING id
                        """, UUID.class, organizationB, unique("FSUP2")),
                unique("PO"));

        String outOfOrg = asStaff(get(PURCHASE_ORDERS + "/" + foreignOrder))
                .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
        String nonexistent = asStaff(get(PURCHASE_ORDERS + "/" + UUID.randomUUID()))
                .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();

        assertThat(JsonPath.<String>read(outOfOrg, "$.code"))
                .as("a matching status with a differing code would still be an existence oracle")
                .isEqualTo(JsonPath.read(nonexistent, "$.code"));
    }

    @Test
    @DisplayName("reading a supplier invoice in another organization by direct id is 404, not 403")
    void cannotReadAnotherOrganizationsSupplierInvoice() throws Exception {
        UUID foreignInvoice = jdbc.queryForObject("""
                INSERT INTO purchasing.supplier_invoice
                    (organization_id, branch_id, supplier_id, invoice_no, supplier_invoice_no,
                     invoice_date, due_date, occurred_at)
                VALUES (?, ?, ?, ?, ?, CURRENT_DATE, CURRENT_DATE, now()) RETURNING id
                """, UUID.class, organizationB,
                jdbc.queryForObject("""
                        INSERT INTO organization.branch (organization_id, code, name) VALUES (?, ?, 'HQ')
                        RETURNING id
                        """, UUID.class, organizationB, unique("FBR3")),
                jdbc.queryForObject("""
                        INSERT INTO supplier.supplier (organization_id, code, name) VALUES (?, ?, 'F')
                        RETURNING id
                        """, UUID.class, organizationB, unique("FSUP3")),
                unique("INV"), unique("SINV"));

        asStaff(get(SUPPLIER_INVOICES + "/" + foreignInvoice)).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("reading a supplier payment in another organization by direct id is 404, not 403")
    void cannotReadAnotherOrganizationsSupplierPayment() throws Exception {
        UUID foreignPayment = jdbc.queryForObject("""
                INSERT INTO purchasing.supplier_payment
                    (organization_id, branch_id, supplier_id, payment_no, amount, payment_method, occurred_at)
                VALUES (?, ?, ?, ?, 100, 'CASH', now()) RETURNING id
                """, UUID.class, organizationB,
                jdbc.queryForObject("""
                        INSERT INTO organization.branch (organization_id, code, name) VALUES (?, ?, 'HQ')
                        RETURNING id
                        """, UUID.class, organizationB, unique("FBR4")),
                jdbc.queryForObject("""
                        INSERT INTO supplier.supplier (organization_id, code, name) VALUES (?, ?, 'F')
                        RETURNING id
                        """, UUID.class, organizationB, unique("FSUP4")),
                unique("PMT"));

        asStaff(get(SUPPLIER_PAYMENTS + "/" + foreignPayment)).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("reading a direct purchase in another organization by direct id is 404, not 403")
    void cannotReadAnotherOrganizationsDirectPurchase() throws Exception {
        UUID foreignPurchase = jdbc.queryForObject("""
                INSERT INTO purchasing.direct_purchase
                    (organization_id, branch_id, warehouse_id, supplier_id, reference_no, occurred_at)
                VALUES (?, ?, ?, ?, ?, now()) RETURNING id
                """, UUID.class, organizationB,
                jdbc.queryForObject("""
                        INSERT INTO organization.branch (organization_id, code, name) VALUES (?, ?, 'HQ')
                        RETURNING id
                        """, UUID.class, organizationB, unique("FBR5")),
                warehouseB,
                jdbc.queryForObject("""
                        INSERT INTO supplier.supplier (organization_id, code, name) VALUES (?, ?, 'F')
                        RETURNING id
                        """, UUID.class, organizationB, unique("FSUP5")),
                unique("DP"));

        asStaff(get(DIRECT_PURCHASES + "/" + foreignPurchase)).andExpect(status().isNotFound());
    }

    // ---------------------------------------------------------------- warehouse scope

    @Test
    @DisplayName("a caller who can see a warehouse (via its organization's READ) but holds no RECEIVE "
            + "there specifically is refused with an ordinary 403, not a silent no-op")
    void cannotReceiveIntoAnotherWarehouseWithoutReceivePermission() throws Exception {
        UUID orderId = createAndApproveOrder(organizationA, branchA, supplierA);
        String orderJson = asStaff(get(PURCHASE_ORDERS + "/" + orderId)).andReturn()
                .getResponse().getContentAsString();
        UUID lineId = UUID.fromString(JsonPath.read(orderJson, "$.lines[0].id"));

        MvcResult result = asStaff(post(GOODS_RECEIPTS)
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"purchaseOrderId":"%s","warehouseId":"%s","occurredAt":"2026-09-20T11:00:00Z",
                                 "lines":[{"purchaseOrderLineId":"%s","uomId":"%s","quantity":1,"unitCost":100.0000}]}
                                """.formatted(orderId, warehouseAOther, lineId, baseUom)))
                .andReturn();
        // staffAtA holds PURCHASING.READ at the whole organization, which hierarchically covers
        // warehouseAOther too (spec §12.1) — the warehouse is genuinely visible, so hiding it behind
        // a 404 would be wrong. What's missing is RECEIVE specifically at that one warehouse.
        assertThat(result.getResponse().getStatus()).isEqualTo(403);
        assertThat(JsonPath.<String>read(result.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("COMMON.FORBIDDEN");
    }

    @Test
    @DisplayName("a caller holding READ and RECEIVE only at another organization's warehouse cannot "
            + "tell a real purchase order apart from a nonexistent one")
    void cannotReceiveWithNoVisibilityInTheOrdersOrganization() throws Exception {
        UUID blindAccount = TestIdentities.account(jdbc, "blind", organizationB);
        UUID blindRole = TestIdentities.role(jdbc, "PURB", "Blind Purchasing Staff", organizationB,
                "PURCHASING.READ", "PURCHASING.RECEIVE");
        // READ at any one warehouse of the order's organization would open it (core plan 19f.3: a
        // purchase order names no warehouse). This account's only grant is in organization B, so
        // doReceive's visibility check fails first — before the warehouse is even looked at (the fix
        // crossOrganizationReceiveIsIndistinguishableFromNonexistent also covers) — identically to
        // a purchase order that was never created.
        TestIdentities.assign(jdbc, blindAccount, blindRole, "WAREHOUSE", warehouseB);
        String blindBearer = "Bearer " + tokens.issue(PrincipalType.STAFF, blindAccount);

        UUID orderId = createAndApproveOrder(organizationA, branchA, supplierA);
        String orderJson = asStaff(get(PURCHASE_ORDERS + "/" + orderId)).andReturn()
                .getResponse().getContentAsString();
        UUID lineId = UUID.fromString(JsonPath.read(orderJson, "$.lines[0].id"));

        MvcResult result = mvc.perform(post(GOODS_RECEIPTS)
                        .header(HttpHeaders.AUTHORIZATION, blindBearer)
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"purchaseOrderId":"%s","warehouseId":"%s","occurredAt":"2026-09-20T11:00:00Z",
                                 "lines":[{"purchaseOrderLineId":"%s","uomId":"%s","quantity":1,"unitCost":100.0000}]}
                                """.formatted(orderId, warehouseA, lineId, baseUom)))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(404);
        assertThat(JsonPath.<String>read(result.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("PURCHASING.PURCHASE_ORDER_NOT_FOUND");
    }

    @Test
    @DisplayName("a purchase order from another organization cannot be received against through the "
            + "caller's own warehouse, and the refusal doesn't reveal whether the order exists elsewhere")
    void crossOrganizationReceiveIsIndistinguishableFromNonexistent() throws Exception {
        UUID foreignBranch = jdbc.queryForObject("""
                INSERT INTO organization.branch (organization_id, code, name) VALUES (?, ?, 'HQ')
                RETURNING id
                """, UUID.class, organizationB, unique("FBR6"));
        UUID foreignSupplier = jdbc.queryForObject("""
                INSERT INTO supplier.supplier (organization_id, code, name) VALUES (?, ?, 'F')
                RETURNING id
                """, UUID.class, organizationB, unique("FSUP6"));
        UUID foreignProduct = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id)
                VALUES (?, ?, 'Foreign Ghee', ?) RETURNING id
                """, UUID.class, organizationB, unique("FGHE"), baseUom);
        UUID foreignOrder = jdbc.queryForObject("""
                INSERT INTO purchasing.purchase_order
                    (organization_id, branch_id, supplier_id, po_no, status, occurred_at)
                VALUES (?, ?, ?, ?, 'APPROVED', now()) RETURNING id
                """, UUID.class, organizationB, foreignBranch, foreignSupplier, unique("FPO"));
        UUID foreignLine = jdbc.queryForObject("""
                INSERT INTO purchasing.purchase_order_line
                    (purchase_order_id, line_no, product_id, uom_id, ordered_quantity, unit_cost)
                VALUES (?, 1, ?, ?, 10, 100.0000) RETURNING id
                """, UUID.class, foreignOrder, foreignProduct, baseUom);

        String foreignAttempt = """
                {"purchaseOrderId":"%s","warehouseId":"%s","occurredAt":"2026-09-20T11:00:00Z",
                 "lines":[{"purchaseOrderLineId":"%s","uomId":"%s","quantity":1,"unitCost":100.0000}]}
                """.formatted(foreignOrder, warehouseA, foreignLine, baseUom);
        MvcResult foreignResult = asStaff(post(GOODS_RECEIPTS)
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON).content(foreignAttempt))
                .andReturn();

        String nonexistentAttempt = """
                {"purchaseOrderId":"%s","warehouseId":"%s","occurredAt":"2026-09-20T11:00:00Z",
                 "lines":[{"purchaseOrderLineId":"%s","uomId":"%s","quantity":1,"unitCost":100.0000}]}
                """.formatted(UUID.randomUUID(), warehouseA, UUID.randomUUID(), baseUom);
        MvcResult nonexistentResult = asStaff(post(GOODS_RECEIPTS)
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON).content(nonexistentAttempt))
                .andReturn();

        assertThat(foreignResult.getResponse().getStatus()).isEqualTo(404);
        assertThat(nonexistentResult.getResponse().getStatus()).isEqualTo(404);
        assertThat(JsonPath.<String>read(foreignResult.getResponse().getContentAsString(), "$.code"))
                .as("a real order in another organization must return the identical code a "
                        + "nonexistent one does — otherwise the response itself is the oracle")
                .isEqualTo(JsonPath.read(nonexistentResult.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("PURCHASING.PURCHASE_ORDER_NOT_FOUND");
    }

    @Test
    @DisplayName("a caller who can see a warehouse but holds no DIRECT_PURCHASE there specifically "
            + "is refused with an ordinary 403, not a silent no-op")
    void cannotDirectPurchaseIntoAnotherWarehouseWithoutPermission() throws Exception {
        MvcResult result = asStaff(post(DIRECT_PURCHASES)
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","supplierId":"%s",
                                 "occurredAt":"2026-09-20T10:00:00Z",
                                 "lines":[{"productId":"%s","uomId":"%s","quantity":1,"unitCost":50.0000}]}
                                """.formatted(organizationA, branchA, warehouseAOther, supplierA,
                                product, baseUom)))
                .andReturn();
        // Same reasoning as cannotReceiveIntoAnotherWarehouseWithoutReceivePermission — staffAtA's
        // organization-level READ makes warehouseAOther genuinely visible, so 403, not 404.
        assertThat(result.getResponse().getStatus()).isEqualTo(403);
        assertThat(JsonPath.<String>read(result.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("COMMON.FORBIDDEN");
    }

    @Test
    @DisplayName("a direct purchase into a warehouse with no visibility at all is 404, not 403")
    void cannotDirectPurchaseIntoAWarehouseWithNoVisibilityAtAll() throws Exception {
        UUID blindAccount = TestIdentities.account(jdbc, "blind2", organizationA);
        UUID blindRole = TestIdentities.role(jdbc, "PURB2", "Blind Purchasing Staff", organizationA,
                "PURCHASING.READ", "PURCHASING.DIRECT_PURCHASE");
        TestIdentities.assign(jdbc, blindAccount, blindRole, "WAREHOUSE", warehouseA);
        String blindBearer = "Bearer " + tokens.issue(PrincipalType.STAFF, blindAccount);

        MvcResult result = mvc.perform(post(DIRECT_PURCHASES)
                        .header(HttpHeaders.AUTHORIZATION, blindBearer)
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","supplierId":"%s",
                                 "occurredAt":"2026-09-20T10:00:00Z",
                                 "lines":[{"productId":"%s","uomId":"%s","quantity":1,"unitCost":50.0000}]}
                                """.formatted(organizationA, branchA, warehouseAOther, supplierA,
                                product, baseUom)))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(404);
        assertThat(JsonPath.<String>read(result.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("PURCHASING.WAREHOUSE_NOT_FOUND");
    }

    @Test
    @DisplayName("claiming a foreign organization while using the caller's own real warehouse is refused "
            + "before any foreign branch id is checked — a real branch in that organization and a fake "
            + "one must return the identical code, closing the same ordering oracle "
            + "GoodsReceiptService.doReceive was fixed for")
    void directPurchaseCannotProbeForeignOrganizationViaOwnWarehouse() throws Exception {
        UUID foreignBranch = jdbc.queryForObject("""
                INSERT INTO organization.branch (organization_id, code, name) VALUES (?, ?, 'HQ')
                RETURNING id
                """, UUID.class, organizationB, unique("FBR7"));

        MvcResult withRealForeignBranch = asStaff(post(DIRECT_PURCHASES)
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","supplierId":"%s",
                                 "occurredAt":"2026-09-20T10:00:00Z",
                                 "lines":[{"productId":"%s","uomId":"%s","quantity":1,"unitCost":50.0000}]}
                                """.formatted(organizationB, foreignBranch, warehouseA, supplierA,
                                product, baseUom)))
                .andReturn();
        MvcResult withFakeBranch = asStaff(post(DIRECT_PURCHASES)
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"organizationId":"%s","branchId":"%s","warehouseId":"%s","supplierId":"%s",
                                 "occurredAt":"2026-09-20T10:00:00Z",
                                 "lines":[{"productId":"%s","uomId":"%s","quantity":1,"unitCost":50.0000}]}
                                """.formatted(organizationB, UUID.randomUUID(), warehouseA, supplierA,
                                product, baseUom)))
                .andReturn();

        assertThat(withRealForeignBranch.getResponse().getStatus()).isEqualTo(409);
        assertThat(withFakeBranch.getResponse().getStatus()).isEqualTo(409);
        assertThat(JsonPath.<String>read(withRealForeignBranch.getResponse().getContentAsString(), "$.code"))
                .as("a real branch in a foreign organization must return the identical code a fake one "
                        + "does — the caller's own warehouse-organization mismatch is caught before "
                        + "branch is ever validated")
                .isEqualTo(JsonPath.read(withFakeBranch.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("PURCHASING.WAREHOUSE_INACTIVE");
    }

    @Test
    @DisplayName("sanity: the staff account CAN operate within its own organization and warehouse")
    void staffCanOperateWithinItsOwnScope() throws Exception {
        UUID orderId = createAndApproveOrder(organizationA, branchA, supplierA);
        assertThat(asStaff(get(PURCHASE_ORDERS + "/" + orderId)).andReturn().getResponse().getStatus())
                .isEqualTo(200);

        String orderJson = asStaff(get(PURCHASE_ORDERS + "/" + orderId)).andReturn()
                .getResponse().getContentAsString();
        UUID lineId = UUID.fromString(JsonPath.read(orderJson, "$.lines[0].id"));

        MvcResult receipt = asStaff(post(GOODS_RECEIPTS)
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"purchaseOrderId":"%s","warehouseId":"%s","occurredAt":"2026-09-20T11:00:00Z",
                                 "lines":[{"purchaseOrderLineId":"%s","uomId":"%s","quantity":1,"unitCost":100.0000}]}
                                """.formatted(orderId, warehouseA, lineId, baseUom)))
                .andReturn();
        assertThat(receipt.getResponse().getStatus()).isEqualTo(201);
    }

    @Test
    @DisplayName("plan 13: the supplier statement is scoped to the caller's own organization — a "
            + "staff account with no grant in the foreign organization is refused")
    void cannotReadAnotherOrganizationsSupplierStatement() throws Exception {
        MvcResult result = asStaff(get("/api/v1/suppliers/" + supplierA + "/statement")
                        .param("organizationId", organizationB.toString()))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(403);
        assertThat(JsonPath.<String>read(result.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("COMMON.FORBIDDEN");
    }

    @Test
    @DisplayName("plan 13: a nonexistent supplier id and a real supplier from another organization "
            + "return the identical statement error, under the caller's own organization")
    void supplierStatementForNonexistentAndForeignSupplierIsIndistinguishable() throws Exception {
        UUID foreignSupplier = jdbc.queryForObject("""
                INSERT INTO supplier.supplier (organization_id, code, name) VALUES (?, ?, 'F')
                RETURNING id
                """, UUID.class, organizationB, unique("FSUP8"));

        MvcResult withForeignSupplier = asStaff(get("/api/v1/suppliers/" + foreignSupplier + "/statement")
                        .param("organizationId", organizationA.toString()))
                .andReturn();
        MvcResult withFakeSupplier = asStaff(get("/api/v1/suppliers/" + UUID.randomUUID() + "/statement")
                        .param("organizationId", organizationA.toString()))
                .andReturn();

        assertThat(withForeignSupplier.getResponse().getStatus()).isEqualTo(409);
        assertThat(withFakeSupplier.getResponse().getStatus()).isEqualTo(409);
        assertThat(JsonPath.<String>read(withForeignSupplier.getResponse().getContentAsString(), "$.code"))
                .isEqualTo(JsonPath.read(withFakeSupplier.getResponse().getContentAsString(), "$.code"))
                .isEqualTo("PURCHASING.SUPPLIER_INACTIVE");
    }
}
