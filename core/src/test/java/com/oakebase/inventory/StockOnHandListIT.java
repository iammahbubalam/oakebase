package com.oakebase.inventory;

import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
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
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Core plan 19d: what is in a warehouse — {@code GET /inventory/balances} as a cursor page of
 * balance rows, product by product (one row per batch for a tracked product), each naming its
 * product, empty rows hidden unless asked for. Balances are seeded with raw SQL straight into
 * {@code stock_balance}, so the list is read against rows the ledger code did not write.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("stock on hand for a warehouse")
class StockOnHandListIT extends AbstractIntegrationTest {

    private static final String NIL_BATCH = "00000000-0000-0000-0000-000000000000";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;
    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private String bearer;
    private UUID warehouse;
    private UUID milk;
    private UUID ghee;
    private UUID soap;
    private UUID gheeLot1;
    private UUID gheeLot2;

    @BeforeEach
    void seed() {
        bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
        UUID org = TestIdentities.organization(jdbc, "STK");
        warehouse = jdbc.queryForObject("INSERT INTO organization.warehouse (organization_id, code, name) VALUES (?, 'MAIN', 'Main') RETURNING id",
                UUID.class, org);
        UUID other = jdbc.queryForObject("INSERT INTO organization.warehouse (organization_id, code, name) VALUES (?, 'SHOP', 'Shop') RETURNING id",
                UUID.class, org);
        UUID uom = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre') RETURNING id",
                UUID.class, UniqueCode.of("L"));
        // Inserted in this order so their UUIDv7 ids — the list's sort key — are in this order too.
        milk = product(org, "MILK", "Fresh Milk", uom, false);
        ghee = product(org, "GHEE", "Pure Ghee", uom, true);
        soap = product(org, "SOAP", "Bath Soap", uom, false);
        gheeLot1 = batch(ghee, "LOT-1");
        gheeLot2 = batch(ghee, "LOT-2");

        balance(warehouse, milk, NIL_BATCH, "40", "5");
        balance(warehouse, ghee, gheeLot1.toString(), "10", "0");
        balance(warehouse, ghee, gheeLot2.toString(), "3", "0");
        balance(warehouse, soap, NIL_BATCH, "0", "0"); // emptied — the row stays, the list hides it
        balance(other, milk, NIL_BATCH, "99", "0");    // another warehouse's stock never appears
    }

    private UUID product(UUID org, String code, String name, UUID uom, boolean batchTracked) {
        return jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id, is_batch_tracked, shelf_life_days)
                VALUES (?, ?, ?, ?, ?, ?) RETURNING id
                """, UUID.class, org, code, name, uom, batchTracked, batchTracked ? 365 : null);
    }

    private UUID batch(UUID product, String batchNo) {
        return jdbc.queryForObject("INSERT INTO inventory.batch (product_id, batch_no) VALUES (?, ?) RETURNING id",
                UUID.class, product, batchNo);
    }

    private void balance(UUID where, UUID product, String batch, String onHand, String reserved) {
        jdbc.update("""
                INSERT INTO inventory.stock_balance (warehouse_id, product_id, batch_id, quantity_on_hand, quantity_reserved, avg_unit_cost)
                VALUES (?, ?, ?::uuid, ?::numeric, ?::numeric, 50)
                """, where, product, batch, onHand, reserved);
    }

    private JsonNode page(String... params) throws Exception {
        MockHttpServletRequestBuilder request = get("/api/v1/inventory/balances").header(HttpHeaders.AUTHORIZATION, bearer)
                .param("warehouseId", warehouse.toString());
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        MvcResult result = mvc.perform(request).andReturn();
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(200);
        return json.readTree(result.getResponse().getContentAsString());
    }

    /** "productCode/batch-or-dash onHand" for every row across every page at {@code limit=2}. */
    private List<String> walk(String... filters) throws Exception {
        List<String> rows = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            List<String> params = new ArrayList<>(List.of("limit", "2"));
            params.addAll(List.of(filters));
            if (cursor != null) {
                params.addAll(List.of("cursor", cursor));
            }
            JsonNode page = page(params.toArray(String[]::new));
            page.get("items").forEach(item -> rows.add(item.get("productCode").stringValue() + "/"
                    + (item.get("batchId").isNull() ? "-" : item.get("batchId").stringValue().equals(gheeLot1.toString())
                    ? "LOT-1" : "LOT-2") + " " + item.get("quantityOnHand").decimalValue().stripTrailingZeros().toPlainString()));
            cursor = page.get("nextCursor").isNull() ? null : page.get("nextCursor").stringValue();
            assertThat(++pages).isLessThan(10);
        } while (cursor != null);
        return rows;
    }

    @Test
    @DisplayName("walks the warehouse product by product, a row per batch, empty rows hidden, other warehouses absent")
    void walksTheWarehouse() throws Exception {
        assertThat(walk()).containsExactly("MILK/- 40", "GHEE/LOT-1 10", "GHEE/LOT-2 3");

        JsonNode first = page("limit", "1").get("items").get(0);
        assertThat(first.get("productName").stringValue()).isEqualTo("Fresh Milk");
        assertThat(first.get("quantityReserved").decimalValue()).isEqualByComparingTo("5");
        assertThat(first.get("totalValue").decimalValue()).isEqualByComparingTo("2000");
    }

    @Test
    @DisplayName("includeEmpty shows the emptied rows; productId narrows to one product's rows")
    void includeEmptyAndProductFilter() throws Exception {
        assertThat(walk("includeEmpty", "true")).containsExactly("MILK/- 40", "GHEE/LOT-1 10", "GHEE/LOT-2 3", "SOAP/- 0");
        assertThat(walk("productId", ghee.toString())).containsExactly("GHEE/LOT-1 10", "GHEE/LOT-2 3");
        assertThat(walk("productId", ghee.toString(), "batchId", gheeLot2.toString())).containsExactly("GHEE/LOT-2 3");
        assertThat(walk("productId", soap.toString())).isEmpty();
        assertThat(walk("productId", soap.toString(), "includeEmpty", "true")).containsExactly("SOAP/- 0");
    }

    @Test
    @DisplayName("a page of three costs the same statements as a page of one — product names are batched")
    void pageCostDoesNotGrowWithRows() {
        long one = StatementCount.of(entityManagerFactory, () -> quietly("1")).statements();
        long three = StatementCount.of(entityManagerFactory, () -> quietly("3")).statements();
        assertThat(three).isEqualTo(one);
    }

    private JsonNode quietly(String limit) {
        try {
            return page("limit", limit);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
