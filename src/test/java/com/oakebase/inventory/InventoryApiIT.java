package com.oakebase.inventory;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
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

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * The vertical slice, end to end: HTTP in, database out, real Postgres. Conventions as in
 * {@code organization.OrganizationApiIT}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("inventory API")
class InventoryApiIT extends AbstractIntegrationTest {

    private static final String ADJUSTMENTS = "/api/v1/inventory/adjustments";
    private static final String TRANSFERS = "/api/v1/inventory/transfers";
    private static final String BALANCES = "/api/v1/inventory/balances";
    private static final String MOVEMENTS = "/api/v1/inventory/movements";
    private static final String BATCHES = "/api/v1/inventory/batches";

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
    private UUID warehouseA;
    private UUID warehouseB;
    private UUID product;
    private UUID trackedProduct;

    private static String unique(String prefix) {
        return prefix + (System.nanoTime() % 1000000);
    }

    @BeforeEach
    void setUp() {
        organization = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'API Co') RETURNING id
                """, UUID.class, unique("AO"));

        warehouseA = jdbc.queryForObject("""
                INSERT INTO organization.warehouse (organization_id, code, name)
                VALUES (?, ?, 'Dhaka Store') RETURNING id
                """, UUID.class, organization, unique("WA"));

        warehouseB = jdbc.queryForObject("""
                INSERT INTO organization.warehouse (organization_id, code, name)
                VALUES (?, ?, 'Chattogram Store') RETURNING id
                """, UUID.class, organization, unique("WB"));

        UUID uom = jdbc.queryForObject("""
                INSERT INTO catalog.uom (code, name) VALUES (?, 'Kilogram') RETURNING id
                """, UUID.class, unique("KG"));

        product = jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id)
                VALUES (?, ?, 'Milk', ?) RETURNING id
                """, UUID.class, organization, unique("MILK"), uom);

        trackedProduct = jdbc.queryForObject("""
                INSERT INTO catalog.product
                    (organization_id, code, name, base_uom_id, is_batch_tracked, shelf_life_days)
                VALUES (?, ?, 'Packeted Milk', ?, true, 7) RETURNING id
                """, UUID.class, organization, unique("PMILK"), uom);

        UUID account = TestIdentities.superAdmin(jdbc);
        bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, account);
    }

    private ResultActions perform(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer));
    }

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode adjust(String bodyJson) throws Exception {
        MvcResult result = perform(post(ADJUSTMENTS)
                        .contentType(MediaType.APPLICATION_JSON).content(bodyJson))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return body(result);
    }

    // ---------------------------------------------------------------- adjustments

    @Nested
    @DisplayName("adjustments")
    class Adjustments {

        @Test
        @DisplayName("an opening balance, then a second receipt, proves the moving average")
        void openingBalanceThenSecondReceipt() throws Exception {
            adjust("""
                    {"warehouseId":"%s","productId":"%s","quantity":500,"unitCost":45.50,
                     "reasonCode":"OPENING_BALANCE"}
                    """.formatted(warehouseA, product));

            JsonNode balance = perform(get(BALANCES)
                            .param("warehouseId", warehouseA.toString())
                            .param("productId", product.toString()))
                    .andReturn().getResponse().getContentAsString()
                    .transform(s -> {
                        try {
                            return json.readTree(s).get(0);
                        } catch (Exception e) {
                            throw new RuntimeException(e);
                        }
                    });
            assertThat(balance.get("avgUnitCost").decimalValue()).isEqualByComparingTo("45.5000");

            adjust("""
                    {"warehouseId":"%s","productId":"%s","quantity":500,"unitCost":47.50,
                     "reasonCode":"OPENING_BALANCE"}
                    """.formatted(warehouseA, product));

            JsonNode found = perform(get(BALANCES)
                            .param("warehouseId", warehouseA.toString())
                            .param("productId", product.toString()))
                    .andReturn().getResponse().getContentAsString()
                    .transform(s -> {
                        try {
                            return json.readTree(s).get(0);
                        } catch (Exception e) {
                            throw new RuntimeException(e);
                        }
                    });
            assertThat(found.get("avgUnitCost").decimalValue()).isEqualByComparingTo("46.5000");
            assertThat(found.get("quantityOnHand").decimalValue()).isEqualByComparingTo("1000");
        }

        @Test
        @DisplayName("a WASTAGE reason on a positive quantity is refused, not accepted")
        void wastageOnPositiveQuantityRefused() throws Exception {
            MvcResult result = perform(post(ADJUSTMENTS)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"warehouseId":"%s","productId":"%s","quantity":10,
                                     "unitCost":1,"reasonCode":"WASTAGE"}
                                    """.formatted(warehouseA, product)))
                    .andReturn();

            assertThat(result.getResponse().getStatus()).isEqualTo(400);
            assertThat(body(result).get("code").stringValue())
                    .isEqualTo("INVENTORY.ADJUSTMENT_REASON_INVALID_FOR_DIRECTION");
        }

        @Test
        @DisplayName("reasonCode is required")
        void reasonCodeRequired() throws Exception {
            MvcResult result = perform(post(ADJUSTMENTS)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"warehouseId":"%s","productId":"%s","quantity":10,"unitCost":1}
                                    """.formatted(warehouseA, product)))
                    .andReturn();

            assertThat(result.getResponse().getStatus()).isEqualTo(400);
        }

        @Test
        @DisplayName("an issue larger than what's on hand, on a warehouse that denies negative stock, is refused")
        void insufficientStockRefused() throws Exception {
            adjust("""
                    {"warehouseId":"%s","productId":"%s","quantity":5,"unitCost":10,
                     "reasonCode":"OPENING_BALANCE"}
                    """.formatted(warehouseA, product));

            MvcResult result = perform(post(ADJUSTMENTS)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"warehouseId":"%s","productId":"%s","quantity":-500,
                                     "unitCost":0,"reasonCode":"RECOUNT"}
                                    """.formatted(warehouseA, product)))
                    .andReturn();

            assertThat(result.getResponse().getStatus()).isEqualTo(409);
            assertThat(body(result).get("code").stringValue()).isEqualTo("INVENTORY.INSUFFICIENT_STOCK");
        }

        @Test
        @DisplayName("an OUT adjustment ignores the caller's unit cost and uses the current average")
        void outAdjustmentIgnoresCallerUnitCost() throws Exception {
            adjust("""
                    {"warehouseId":"%s","productId":"%s","quantity":100,"unitCost":5,
                     "reasonCode":"OPENING_BALANCE"}
                    """.formatted(warehouseA, product));

            JsonNode wastage = adjust("""
                    {"warehouseId":"%s","productId":"%s","quantity":-10,"unitCost":999,
                     "reasonCode":"WASTAGE"}
                    """.formatted(warehouseA, product));

            assertThat(wastage.get("unitCost").decimalValue()).isEqualByComparingTo("5.0000");
        }

        @Test
        @DisplayName("a batch-tracked product without a batch is refused")
        void batchRequired() throws Exception {
            MvcResult result = perform(post(ADJUSTMENTS)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"warehouseId":"%s","productId":"%s","quantity":1,
                                     "unitCost":1,"reasonCode":"OPENING_BALANCE"}
                                    """.formatted(warehouseA, trackedProduct)))
                    .andReturn();

            assertThat(result.getResponse().getStatus()).isEqualTo(400);
            assertThat(body(result).get("code").stringValue()).isEqualTo("INVENTORY.BATCH_REQUIRED");
        }
    }

    // ---------------------------------------------------------------- transfers

    @Nested
    @DisplayName("transfers")
    class Transfers {

        @Test
        @DisplayName("moves stock from one warehouse to another, both movements in the ledger")
        void transferMovesStock() throws Exception {
            adjust("""
                    {"warehouseId":"%s","productId":"%s","quantity":500,"unitCost":10,
                     "reasonCode":"OPENING_BALANCE"}
                    """.formatted(warehouseA, product));

            MvcResult result = perform(post(TRANSFERS)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"productId":"%s","quantity":100,
                                     "fromWarehouseId":"%s","toWarehouseId":"%s"}
                                    """.formatted(product, warehouseA, warehouseB)))
                    .andReturn();
            assertThat(result.getResponse().getStatus()).isEqualTo(201);

            String balancesA = perform(get(BALANCES)
                            .param("warehouseId", warehouseA.toString())
                            .param("productId", product.toString()))
                    .andReturn().getResponse().getContentAsString();
            assertThat(json.readTree(balancesA).get(0).get("quantityOnHand").decimalValue())
                    .isEqualByComparingTo("400");

            String balancesB = perform(get(BALANCES)
                            .param("warehouseId", warehouseB.toString())
                            .param("productId", product.toString()))
                    .andReturn().getResponse().getContentAsString();
            assertThat(json.readTree(balancesB).get(0).get("quantityOnHand").decimalValue())
                    .isEqualByComparingTo("100");
        }

        @Test
        @DisplayName("source and destination the same warehouse is refused")
        void sameWarehouseRefused() throws Exception {
            MvcResult result = perform(post(TRANSFERS)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"productId":"%s","quantity":1,
                                     "fromWarehouseId":"%s","toWarehouseId":"%s"}
                                    """.formatted(product, warehouseA, warehouseA)))
                    .andReturn();

            assertThat(result.getResponse().getStatus()).isEqualTo(400);
            assertThat(body(result).get("code").stringValue())
                    .isEqualTo("INVENTORY.SAME_WAREHOUSE_TRANSFER");
        }
    }

    // ---------------------------------------------------------------- movements

    @Nested
    @DisplayName("movements")
    class Movements {

        @Test
        @DisplayName("filters by reasonCode")
        void filtersByReasonCode() throws Exception {
            adjust("""
                    {"warehouseId":"%s","productId":"%s","quantity":100,"unitCost":10,
                     "reasonCode":"OPENING_BALANCE"}
                    """.formatted(warehouseA, product));
            adjust("""
                    {"warehouseId":"%s","productId":"%s","quantity":-5,"unitCost":0,
                     "reasonCode":"WASTAGE"}
                    """.formatted(warehouseA, product));

            String body = perform(get(MOVEMENTS)
                            .param("warehouseId", warehouseA.toString())
                            .param("reasonCode", "WASTAGE"))
                    .andReturn().getResponse().getContentAsString();

            JsonNode entries = json.readTree(body).get("entries");
            assertThat(entries).hasSize(1);
            assertThat(entries.get(0).get("reasonCode").stringValue()).isEqualTo("WASTAGE");
        }

        @Test
        @DisplayName("is paginated with a cursor")
        void isPaginated() throws Exception {
            for (int i = 0; i < 5; i++) {
                adjust("""
                        {"warehouseId":"%s","productId":"%s","quantity":1,"unitCost":1,
                         "reasonCode":"OPENING_BALANCE"}
                        """.formatted(warehouseA, product));
            }

            String firstPage = perform(get(MOVEMENTS)
                            .param("warehouseId", warehouseA.toString())
                            .param("limit", "2"))
                    .andReturn().getResponse().getContentAsString();
            JsonNode firstJson = json.readTree(firstPage);
            assertThat(firstJson.get("entries")).hasSize(2);
            String cursor = firstJson.get("nextCursor").stringValue();
            assertThat(cursor).isNotNull();

            String secondPage = perform(get(MOVEMENTS)
                            .param("warehouseId", warehouseA.toString())
                            .param("limit", "2")
                            .param("cursor", cursor))
                    .andReturn().getResponse().getContentAsString();
            JsonNode secondEntries = json.readTree(secondPage).get("entries");
            assertThat(secondEntries).hasSize(2);

            assertThat(firstJson.get("entries").get(0).get("id").stringValue())
                    .isNotEqualTo(secondEntries.get(0).get("id").stringValue());
        }
    }

    // ---------------------------------------------------------------- batches

    @Nested
    @DisplayName("batches")
    class Batches {

        private JsonNode createBatch() throws Exception {
            MvcResult result = perform(post(BATCHES)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"productId":"%s","batchNo":"%s","manufacturedOn":"2026-09-01",
                                     "expiresOn":"2026-09-30"}
                                    """.formatted(trackedProduct, unique("B"))))
                    .andReturn();
            assertThat(result.getResponse().getStatus()).isEqualTo(201);
            return body(result);
        }

        @Test
        @DisplayName("create, then adjust against it")
        void createThenAdjust() throws Exception {
            JsonNode batch = createBatch();
            String batchId = batch.get("id").stringValue();

            MvcResult result = perform(post(ADJUSTMENTS)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"warehouseId":"%s","productId":"%s","batchId":"%s",
                                     "quantity":50,"unitCost":45,"reasonCode":"OPENING_BALANCE"}
                                    """.formatted(warehouseA, trackedProduct, batchId)))
                    .andReturn();
            assertThat(result.getResponse().getStatus()).isEqualTo(201);
        }

        @Test
        @DisplayName("expiry before manufacture is rejected")
        void expiryBeforeManufactureRejected() throws Exception {
            MvcResult result = perform(post(BATCHES)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"productId":"%s","batchNo":"%s","manufacturedOn":"2026-09-10",
                                     "expiresOn":"2026-09-01"}
                                    """.formatted(trackedProduct, unique("B"))))
                    .andReturn();
            assertThat(result.getResponse().getStatus()).isEqualTo(400);
        }

        @Test
        @DisplayName("block then activate")
        void blockThenActivate() throws Exception {
            String batchId = createBatch().get("id").stringValue();

            perform(post(BATCHES + "/" + batchId + "/block"))
                    .andReturn();
            String status = perform(get(BATCHES + "/" + batchId))
                    .andReturn().getResponse().getContentAsString();
            assertThat(json.readTree(status).get("status").stringValue()).isEqualTo("BLOCKED");

            perform(post(BATCHES + "/" + batchId + "/activate"));
            String reactivated = perform(get(BATCHES + "/" + batchId))
                    .andReturn().getResponse().getContentAsString();
            assertThat(json.readTree(reactivated).get("status").stringValue()).isEqualTo("ACTIVE");
        }

        @Test
        @DisplayName("issuing against a blocked batch is refused")
        void issueAgainstBlockedBatchRefused() throws Exception {
            String batchId = createBatch().get("id").stringValue();
            adjust("""
                    {"warehouseId":"%s","productId":"%s","batchId":"%s","quantity":10,
                     "unitCost":5,"reasonCode":"OPENING_BALANCE"}
                    """.formatted(warehouseA, trackedProduct, batchId));
            perform(post(BATCHES + "/" + batchId + "/block"));

            MvcResult result = perform(post(ADJUSTMENTS)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"warehouseId":"%s","productId":"%s","batchId":"%s",
                                     "quantity":-1,"unitCost":0,"reasonCode":"WASTAGE"}
                                    """.formatted(warehouseA, trackedProduct, batchId)))
                    .andReturn();

            assertThat(result.getResponse().getStatus()).isEqualTo(409);
            assertThat(body(result).get("code").stringValue()).isEqualTo("INVENTORY.BATCH_NOT_ACTIVE");
        }

        @Test
        @DisplayName("an EXPIRED batch cannot be blocked, activated, or issued from — seeded directly, since nothing in this slice produces EXPIRED on its own")
        void expiredBatchIsTerminal() throws Exception {
            UUID batchId = jdbc.queryForObject("""
                    INSERT INTO inventory.batch (product_id, batch_no, status)
                    VALUES (?, ?, 'EXPIRED') RETURNING id
                    """, UUID.class, trackedProduct, unique("EXP"));

            MvcResult blockResult = perform(post(BATCHES + "/" + batchId + "/block")).andReturn();
            assertThat(blockResult.getResponse().getStatus()).isEqualTo(409);
            assertThat(body(blockResult).get("code").stringValue()).isEqualTo("INVENTORY.BATCH_EXPIRED");

            MvcResult activateResult = perform(post(BATCHES + "/" + batchId + "/activate")).andReturn();
            assertThat(activateResult.getResponse().getStatus()).isEqualTo(409);
            assertThat(body(activateResult).get("code").stringValue()).isEqualTo("INVENTORY.BATCH_EXPIRED");

            MvcResult issueResult = perform(post(ADJUSTMENTS)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"warehouseId":"%s","productId":"%s","batchId":"%s",
                                     "quantity":-1,"unitCost":0,"reasonCode":"WASTAGE"}
                                    """.formatted(warehouseA, trackedProduct, batchId)))
                    .andReturn();
            assertThat(issueResult.getResponse().getStatus()).isEqualTo(409);
            assertThat(body(issueResult).get("code").stringValue()).isEqualTo("INVENTORY.BATCH_NOT_ACTIVE");
        }

        @Test
        @DisplayName("a duplicate batch number for the same product is refused")
        void duplicateBatchNoRefused() throws Exception {
            String batchNo = unique("DUP");
            perform(post(BATCHES)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                            {"productId":"%s","batchNo":"%s"}
                            """.formatted(trackedProduct, batchNo)));

            MvcResult result = perform(post(BATCHES)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"productId":"%s","batchNo":"%s"}
                                    """.formatted(trackedProduct, batchNo)))
                    .andReturn();

            assertThat(result.getResponse().getStatus()).isEqualTo(409);
            assertThat(body(result).get("code").stringValue()).isEqualTo("INVENTORY.BATCH_NO_TAKEN");
        }
    }
}
