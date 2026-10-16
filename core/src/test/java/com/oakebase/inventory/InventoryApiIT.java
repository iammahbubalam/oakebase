package com.oakebase.inventory;

import com.oakebase.platform.api.security.PrincipalType;
import com.oakebase.platform.api.security.TokenIssuer;
import com.oakebase.support.AbstractIntegrationTest;
import com.oakebase.support.TestIdentities;
import com.oakebase.support.UniqueCode;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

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
    private UUID stockLocationA;
    private UUID stockLocationB;
    private UUID product;
    private UUID trackedProduct;

    private static String unique(String prefix) {
        return UniqueCode.of(prefix);
    }

    @BeforeEach
    void setUp() {
        organization = jdbc.queryForObject("""
                INSERT INTO organization.organization (code, name) VALUES (?, 'API Co') RETURNING id
                """, UUID.class, unique("AO"));
        TestIdentities.withBooks(jdbc, organization);
        TestIdentities.transitLocation(jdbc, organization);

        stockLocationA = TestIdentities.locationOf(jdbc, "WAREHOUSE", organization, unique("WA"), "Dhaka Store", null, false);

        stockLocationB = TestIdentities.locationOf(jdbc, "WAREHOUSE", organization, unique("WB"), "Chattogram Store", null, false);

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

    /** A POST to a ledger endpoint with a fresh Idempotency-Key (rule 13). */
    private MvcResult postLedger(String path, String bodyJson) throws Exception {
        return perform(post(path)
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .content(bodyJson))
                .andReturn();
    }

    /** A POST to a ledger endpoint reusing a caller-chosen key — for the replay test. */
    private MvcResult postLedger(String path, String key, String bodyJson) throws Exception {
        return perform(post(path)
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", key)
                        .content(bodyJson))
                .andReturn();
    }

    private JsonNode adjust(String bodyJson) throws Exception {
        MvcResult result = postLedger(ADJUSTMENTS, bodyJson);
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
                    {"locationId":"%s","productId":"%s","quantity":500,"unitCost":45.50,
                     "reasonCode":"OPENING_BALANCE"}
                    """.formatted(stockLocationA, product));

            JsonNode balance = perform(get(BALANCES)
                            .param("locationId", stockLocationA.toString())
                            .param("productId", product.toString()))
                    .andReturn().getResponse().getContentAsString()
                    .transform(s -> {
                        try {
                            return json.readTree(s).get("items").get(0);
                        } catch (Exception e) {
                            throw new RuntimeException(e);
                        }
                    });
            assertThat(balance.get("avgUnitCost").asDecimal()).isEqualByComparingTo("45.5000");

            adjust("""
                    {"locationId":"%s","productId":"%s","quantity":500,"unitCost":47.50,
                     "reasonCode":"OPENING_BALANCE"}
                    """.formatted(stockLocationA, product));

            JsonNode found = perform(get(BALANCES)
                            .param("locationId", stockLocationA.toString())
                            .param("productId", product.toString()))
                    .andReturn().getResponse().getContentAsString()
                    .transform(s -> {
                        try {
                            return json.readTree(s).get("items").get(0);
                        } catch (Exception e) {
                            throw new RuntimeException(e);
                        }
                    });
            assertThat(found.get("avgUnitCost").asDecimal()).isEqualByComparingTo("46.5000");
            assertThat(found.get("quantityOnHand").asDecimal()).isEqualByComparingTo("1000");
        }

        @Test
        @DisplayName("a WASTAGE reason on a positive quantity is refused, not accepted")
        void wastageOnPositiveQuantityRefused() throws Exception {
            MvcResult result = postLedger(ADJUSTMENTS, """
                    {"locationId":"%s","productId":"%s","quantity":10,
                     "unitCost":1,"reasonCode":"WASTAGE"}
                    """.formatted(stockLocationA, product));

            assertThat(result.getResponse().getStatus()).isEqualTo(400);
            assertThat(body(result).get("code").stringValue())
                    .isEqualTo("INVENTORY.ADJUSTMENT_REASON_INVALID_FOR_DIRECTION");
        }

        @Test
        @DisplayName("reasonCode is required")
        void reasonCodeRequired() throws Exception {
            MvcResult result = postLedger(ADJUSTMENTS, """
                    {"locationId":"%s","productId":"%s","quantity":10,"unitCost":1}
                    """.formatted(stockLocationA, product));

            assertThat(result.getResponse().getStatus()).isEqualTo(400);
        }

        @Test
        @DisplayName("an issue larger than what's on hand, on a stock location that denies negative stock, is refused")
        void insufficientStockRefused() throws Exception {
            adjust("""
                    {"locationId":"%s","productId":"%s","quantity":5,"unitCost":10,
                     "reasonCode":"OPENING_BALANCE"}
                    """.formatted(stockLocationA, product));

            MvcResult result = postLedger(ADJUSTMENTS, """
                    {"locationId":"%s","productId":"%s","quantity":-500,
                     "unitCost":0,"reasonCode":"RECOUNT"}
                    """.formatted(stockLocationA, product));

            assertThat(result.getResponse().getStatus()).isEqualTo(409);
            assertThat(body(result).get("code").stringValue()).isEqualTo("INVENTORY.INSUFFICIENT_STOCK");
        }

        @Test
        @DisplayName("an OUT adjustment ignores the caller's unit cost and uses the current average")
        void outAdjustmentIgnoresCallerUnitCost() throws Exception {
            adjust("""
                    {"locationId":"%s","productId":"%s","quantity":100,"unitCost":5,
                     "reasonCode":"OPENING_BALANCE"}
                    """.formatted(stockLocationA, product));

            JsonNode wastage = adjust("""
                    {"locationId":"%s","productId":"%s","quantity":-10,"unitCost":999,
                     "reasonCode":"WASTAGE"}
                    """.formatted(stockLocationA, product));

            assertThat(wastage.get("unitCost").asDecimal()).isEqualByComparingTo("5.0000");
        }

        @Test
        @DisplayName("a batch-tracked product without a batch is refused")
        void batchRequired() throws Exception {
            MvcResult result = postLedger(ADJUSTMENTS, """
                    {"locationId":"%s","productId":"%s","quantity":1,
                     "unitCost":1,"reasonCode":"OPENING_BALANCE"}
                    """.formatted(stockLocationA, trackedProduct));

            assertThat(result.getResponse().getStatus()).isEqualTo(400);
            assertThat(body(result).get("code").stringValue()).isEqualTo("INVENTORY.BATCH_REQUIRED");
        }

        @Test
        @DisplayName("a stock location that permits negative stock can be issued below zero")
        void negativeStockAllowedWhenStockLocationPermitsIt() throws Exception {
            UUID permissive = TestIdentities.locationOf(jdbc, "WAREHOUSE", organization, unique("NW"), "Shop Floor", null, true);

            adjust("""
                    {"locationId":"%s","productId":"%s","quantity":10,"unitCost":5,
                     "reasonCode":"OPENING_BALANCE"}
                    """.formatted(permissive, product));

            MvcResult result = postLedger(ADJUSTMENTS, """
                    {"locationId":"%s","productId":"%s","quantity":-25,"unitCost":0,
                     "reasonCode":"RECOUNT"}
                    """.formatted(permissive, product));
            assertThat(result.getResponse().getStatus())
                    .as("the policy allows it — no INSUFFICIENT_STOCK, no 500 from a DB constraint")
                    .isEqualTo(201);

            JsonNode balance = json.readTree(perform(get(BALANCES)
                            .param("locationId", permissive.toString())
                            .param("productId", product.toString()))
                    .andReturn().getResponse().getContentAsString()).get("items").get(0);
            assertThat(balance.get("quantityOnHand").asDecimal()).isEqualByComparingTo("-15");
        }
    }

    // ---------------------------------------------------------------- transfers

    @Nested
    @DisplayName("transfers")
    class Transfers {

        @Test
        @DisplayName("moves stock from one stock location to another, both movements in the ledger")
        void transferMovesStock() throws Exception {
            adjust("""
                    {"locationId":"%s","productId":"%s","quantity":500,"unitCost":10,
                     "reasonCode":"OPENING_BALANCE"}
                    """.formatted(stockLocationA, product));

            MvcResult result = postLedger(TRANSFERS, """
                    {"productId":"%s","quantity":100,
                     "fromLocationId":"%s","toLocationId":"%s"}
                    """.formatted(product, stockLocationA, stockLocationB));
            assertThat(result.getResponse().getStatus()).isEqualTo(201);
            assertThat(body(result).get("out").get("movementType").stringValue()).isEqualTo("TRANSFER_OUT");
            assertThat(body(result).get("in").get("movementType").stringValue()).isEqualTo("TRANSFER_IN");
            // The instant transfer is a numbered, received document like any other, and nothing is left in transit.
            assertThat(body(result).get("transferNo").stringValue()).startsWith("TRF-");
            assertThat(jdbc.queryForObject("SELECT status FROM inventory.stock_transfer WHERE id = ?", String.class,
                    UUID.fromString(body(result).get("transferId").stringValue()))).isEqualTo("RECEIVED");
            assertThat(jdbc.queryForObject("""
                    SELECT COALESCE(SUM(b.quantity_on_hand), 0) FROM inventory.stock_balance b
                    JOIN organization.location w ON w.id = b.location_id AND w.usage = 'TRANSIT'
                    WHERE w.organization_id = ?""", java.math.BigDecimal.class, organization)).isEqualByComparingTo("0");

            String balancesA = perform(get(BALANCES)
                            .param("locationId", stockLocationA.toString())
                            .param("productId", product.toString()))
                    .andReturn().getResponse().getContentAsString();
            assertThat(json.readTree(balancesA).get("items").get(0).get("quantityOnHand").asDecimal())
                    .isEqualByComparingTo("400");

            String balancesB = perform(get(BALANCES)
                            .param("locationId", stockLocationB.toString())
                            .param("productId", product.toString()))
                    .andReturn().getResponse().getContentAsString();
            assertThat(json.readTree(balancesB).get("items").get(0).get("quantityOnHand").asDecimal())
                    .isEqualByComparingTo("100");
        }

        @Test
        @DisplayName("source and destination the same stock location is refused")
        void sameStockLocationRefused() throws Exception {
            MvcResult result = postLedger(TRANSFERS, """
                    {"productId":"%s","quantity":1,
                     "fromLocationId":"%s","toLocationId":"%s"}
                    """.formatted(product, stockLocationA, stockLocationA));

            assertThat(result.getResponse().getStatus()).isEqualTo(400);
            assertThat(body(result).get("code").stringValue())
                    .isEqualTo("INVENTORY.SAME_LOCATION_TRANSFER");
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
                    {"locationId":"%s","productId":"%s","quantity":100,"unitCost":10,
                     "reasonCode":"OPENING_BALANCE"}
                    """.formatted(stockLocationA, product));
            adjust("""
                    {"locationId":"%s","productId":"%s","quantity":-5,"unitCost":0,
                     "reasonCode":"WASTAGE"}
                    """.formatted(stockLocationA, product));

            String body = perform(get(MOVEMENTS)
                            .param("locationId", stockLocationA.toString())
                            .param("reasonCode", "WASTAGE"))
                    .andReturn().getResponse().getContentAsString();

            JsonNode entries = json.readTree(body).get("items");
            assertThat(entries).hasSize(1);
            assertThat(entries.get(0).get("reasonCode").stringValue()).isEqualTo("WASTAGE");
        }

        @Test
        @DisplayName("keyset pagination walks every row once — no skip, no duplicate")
        void isPaginated() throws Exception {
            for (int i = 0; i < 7; i++) {
                adjust("""
                        {"locationId":"%s","productId":"%s","quantity":1,"unitCost":1,
                         "reasonCode":"OPENING_BALANCE"}
                        """.formatted(stockLocationA, product));
            }

            java.util.List<String> seen = new java.util.ArrayList<>();
            String cursor = null;
            for (int page = 0; page < 10; page++) {
                var request = get(MOVEMENTS)
                        .param("locationId", stockLocationA.toString())
                        .param("limit", "3");
                if (cursor != null) {
                    request.param("cursor", cursor);
                }
                JsonNode body = json.readTree(perform(request)
                        .andReturn().getResponse().getContentAsString());
                for (JsonNode entry : body.get("items")) {
                    seen.add(entry.get("id").stringValue());
                }
                if (body.get("nextCursor").isNull()) {
                    break;
                }
                cursor = body.get("nextCursor").stringValue();
            }

            assertThat(seen).as("every movement seen exactly once").hasSize(7).doesNotHaveDuplicates();
        }

        @Test
        @DisplayName("from/to filter on occurred_at")
        void filtersByOccurredAtRange() throws Exception {
            adjust("""
                    {"locationId":"%s","productId":"%s","quantity":1,"unitCost":1,
                     "reasonCode":"OPENING_BALANCE","occurredAt":"2020-01-01T00:00:00Z"}
                    """.formatted(stockLocationA, product));
            adjust("""
                    {"locationId":"%s","productId":"%s","quantity":1,"unitCost":1,
                     "reasonCode":"OPENING_BALANCE","occurredAt":"2026-06-15T00:00:00Z"}
                    """.formatted(stockLocationA, product));

            JsonNode body = json.readTree(perform(get(MOVEMENTS)
                            .param("locationId", stockLocationA.toString())
                            .param("from", "2026-01-01T00:00:00Z")
                            .param("to", "2026-12-31T00:00:00Z"))
                    .andReturn().getResponse().getContentAsString());

            assertThat(body.get("items")).hasSize(1);
            assertThat(body.get("items").get(0).get("occurredAt").stringValue())
                    .startsWith("2026-06-15");
        }
    }

    // ---------------------------------------------------------------- idempotency

    @Nested
    @DisplayName("idempotency")
    class Idempotency {

        @Test
        @DisplayName("the same Idempotency-Key replays the first result and posts nothing new")
        void replayedKeyPostsNothing() throws Exception {
            String key = UUID.randomUUID().toString();
            String bodyJson = """
                    {"locationId":"%s","productId":"%s","quantity":25,"unitCost":10,
                     "reasonCode":"OPENING_BALANCE"}
                    """.formatted(stockLocationA, product);

            MvcResult first = postLedger(ADJUSTMENTS, key, bodyJson);
            MvcResult second = postLedger(ADJUSTMENTS, key, bodyJson);

            assertThat(first.getResponse().getStatus()).isEqualTo(201);
            assertThat(second.getResponse().getStatus()).isEqualTo(201);
            assertThat(body(first).get("id").stringValue())
                    .isEqualTo(body(second).get("id").stringValue());

            JsonNode movements = json.readTree(perform(get(MOVEMENTS)
                            .param("locationId", stockLocationA.toString())
                            .param("productId", product.toString()))
                    .andReturn().getResponse().getContentAsString());
            assertThat(movements.get("items")).as("only one movement, not two").hasSize(1);

            JsonNode balance = json.readTree(perform(get(BALANCES)
                            .param("locationId", stockLocationA.toString())
                            .param("productId", product.toString()))
                    .andReturn().getResponse().getContentAsString()).get("items").get(0);
            assertThat(balance.get("quantityOnHand").asDecimal()).isEqualByComparingTo("25");
        }

        @Test
        @DisplayName("a state-changing request with no Idempotency-Key is refused with 428")
        void missingKeyRefused() throws Exception {
            MvcResult result = perform(post(ADJUSTMENTS)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"locationId":"%s","productId":"%s","quantity":1,"unitCost":1,
                                     "reasonCode":"OPENING_BALANCE"}
                                    """.formatted(stockLocationA, product)))
                    .andReturn();
            assertThat(result.getResponse().getStatus()).isEqualTo(428);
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

            MvcResult result = postLedger(ADJUSTMENTS, """
                    {"locationId":"%s","productId":"%s","batchId":"%s",
                     "quantity":50,"unitCost":45,"reasonCode":"OPENING_BALANCE"}
                    """.formatted(stockLocationA, trackedProduct, batchId));
            assertThat(result.getResponse().getStatus()).isEqualTo(201);
        }

        @Test
        @DisplayName("a batch belonging to a different product is 404 — same code as a nonexistent id")
        void foreignProductBatchIsNotFound() throws Exception {
            JsonNode ownBatch = createBatch();

            // A second batch-tracked product, and a batch of it.
            UUID otherProduct = jdbc.queryForObject("""
                    INSERT INTO catalog.product
                        (organization_id, code, name, base_uom_id, is_batch_tracked, shelf_life_days)
                    VALUES (?, ?, 'Other Packeted', (SELECT base_uom_id FROM catalog.product WHERE id = ?),
                            true, 7) RETURNING id
                    """, UUID.class, organization, unique("OP"), trackedProduct);
            UUID foreignBatch = jdbc.queryForObject("""
                    INSERT INTO inventory.batch (product_id, batch_no) VALUES (?, ?) RETURNING id
                    """, UUID.class, otherProduct, unique("FB"));

            MvcResult withForeignBatch = postLedger(ADJUSTMENTS, """
                    {"locationId":"%s","productId":"%s","batchId":"%s",
                     "quantity":1,"unitCost":1,"reasonCode":"OPENING_BALANCE"}
                    """.formatted(stockLocationA, trackedProduct, foreignBatch));
            MvcResult withNonexistentBatch = postLedger(ADJUSTMENTS, """
                    {"locationId":"%s","productId":"%s","batchId":"%s",
                     "quantity":1,"unitCost":1,"reasonCode":"OPENING_BALANCE"}
                    """.formatted(stockLocationA, trackedProduct, UUID.randomUUID()));

            assertThat(withForeignBatch.getResponse().getStatus()).isEqualTo(404);
            assertThat(withNonexistentBatch.getResponse().getStatus()).isEqualTo(404);
            assertThat(body(withForeignBatch).get("code").stringValue())
                    .as("a batch that belongs to someone else's product looks exactly like one that does not exist")
                    .isEqualTo(body(withNonexistentBatch).get("code").stringValue());
            // ownBatch was only created to prove the fixture is real.
            assertThat(ownBatch.get("id")).isNotNull();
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
        @DisplayName("a blocked batch cannot be moved out, but its stock can still be written off (plan 17 fix round)")
        void issueAgainstBlockedBatchRefused() throws Exception {
            String batchId = createBatch().get("id").stringValue();
            adjust("""
                    {"locationId":"%s","productId":"%s","batchId":"%s","quantity":10,
                     "unitCost":5,"reasonCode":"OPENING_BALANCE"}
                    """.formatted(stockLocationA, trackedProduct, batchId));
            perform(post(BATCHES + "/" + batchId + "/block"));

            MvcResult transfer = postLedger(TRANSFERS, """
                    {"productId":"%s","batchId":"%s","quantity":1,
                     "fromLocationId":"%s","toLocationId":"%s"}
                    """.formatted(trackedProduct, batchId, stockLocationA, stockLocationB));
            assertThat(transfer.getResponse().getStatus()).isEqualTo(409);
            assertThat(body(transfer).get("code").stringValue()).isEqualTo("INVENTORY.BATCH_NOT_ACTIVE");

            MvcResult writeOff = postLedger(ADJUSTMENTS, """
                    {"locationId":"%s","productId":"%s","batchId":"%s",
                     "quantity":-1,"unitCost":0,"reasonCode":"WASTAGE"}
                    """.formatted(stockLocationA, trackedProduct, batchId));
            assertThat(writeOff.getResponse().getStatus()).isEqualTo(201);
        }

        @Test
        @DisplayName("an EXPIRED batch cannot be blocked, activated, or moved out — seeded directly, since nothing in this slice produces EXPIRED on its own")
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

            // Moving it out is refused; writing its stock off is allowed (plan 17 fix round) —
            // covered with real stock in ReservationPublishedApiIT.expiredAndBlockedBatchesCanBeWrittenOff.
            MvcResult issueResult = postLedger(TRANSFERS, """
                    {"productId":"%s","batchId":"%s","quantity":1,
                     "fromLocationId":"%s","toLocationId":"%s"}
                    """.formatted(trackedProduct, batchId, stockLocationA, stockLocationB));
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
