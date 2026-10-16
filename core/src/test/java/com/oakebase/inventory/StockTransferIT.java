package com.oakebase.inventory;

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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Core plan 23c, the owner's story end to end: a location runs out and asks a stock location; the stock location
 * sends what it has; the location confirms what arrived. Also stock location to stock location, location to location and
 * location to stock location, the two other ways of starting a transfer, every refusal, who may do what at which
 * place, replay, and two people racing for the last unit.
 *
 * <p>Stock is seeded through the real adjustment endpoint, never by inserting balances, so the ledger
 * replays to the balances at every point in the test — which is itself asserted (test 2 of the nine).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("stock transfers")
class StockTransferIT extends AbstractIntegrationTest {

    private static final UUID NIL_BATCH = UUID.fromString("00000000-0000-0000-0000-000000000000");
    private static final String READ = "INVENTORY.READ";
    private static final String ADJUST = "INVENTORY.ADJUST";
    private static final String REQUEST = "INVENTORY.TRANSFER_REQUEST";
    private static final String DISPATCH = "INVENTORY.TRANSFER_DISPATCH";
    private static final String RECEIVE = "INVENTORY.TRANSFER_RECEIVE";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;

    private UUID org;
    private UUID otherOrg;
    private UUID central;     // stockLocation
    private UUID cold;        // stockLocation
    private UUID shopOne;     // location
    private UUID shopTwo;     // location
    private UUID closedShop;  // archived location
    private UUID transit;
    private UUID foreignShop;
    private UUID milk;
    private UUID ghee;
    private UUID gheeOld;
    private UUID gheeNew;

    private final Map<String, String> actors = new LinkedHashMap<>();

    @BeforeEach
    void seed() throws Exception {
        org = TestIdentities.organization(jdbc, "TRF");
        TestIdentities.withBooks(jdbc, org);
        otherOrg = TestIdentities.organization(jdbc, "TRG");
        TestIdentities.withBooks(jdbc, otherOrg);
        transit = TestIdentities.transitLocation(jdbc, org);
        central = TestIdentities.locationOf(jdbc, "WAREHOUSE", org, "CENTRAL", "Central Store", null, false);
        cold = TestIdentities.locationOf(jdbc, "COLD_STORAGE", org, "COLD", "Cold Room", null, false);
        shopOne = TestIdentities.locationOf(jdbc, "STORE", org, "ONE", "Shop One", null, false);
        shopTwo = TestIdentities.locationOf(jdbc, "STORE", org, "TWO", "Shop Two", null, false);
        closedShop = TestIdentities.locationOf(jdbc, "STORE", org, "OLD", "Closed Shop", "ARCHIVED", false);
        foreignShop = TestIdentities.locationOf(jdbc, "STORE", otherOrg, "ONE", "Foreign Shop", null, false);
        UUID uom = insert("INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre')", UniqueCode.of("L"));
        milk = insert("INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, 'MILK', 'Milk', ?)", org, uom);
        ghee = insert("INSERT INTO catalog.product (organization_id, code, name, base_uom_id, is_batch_tracked, shelf_life_days) VALUES (?, 'GHEE', 'Ghee', ?, true, 365)", org, uom);
        gheeOld = insert("INSERT INTO inventory.batch (product_id, batch_no) VALUES (?, 'G-OLD')", ghee);
        gheeNew = insert("INSERT INTO inventory.batch (product_id, batch_no) VALUES (?, 'G-NEW')", ghee);

        actors.put("admin", bearer(grant(org, "ORGANIZATION", org, READ, ADJUST, REQUEST, DISPATCH, RECEIVE)));
        actors.put("manager one", bearer(grant(org, "LOCATION", shopOne, READ, REQUEST, RECEIVE)));
        actors.put("manager two", bearer(grant(org, "LOCATION", shopTwo, READ, REQUEST, RECEIVE)));
        actors.put("requester one", bearer(grant(org, "LOCATION", shopOne, REQUEST)));   // may ask, nothing else
        actors.put("central keeper", bearer(grant(org, "LOCATION", central, READ, DISPATCH, RECEIVE)));
        actors.put("cold keeper", bearer(grant(org, "LOCATION", cold, READ, DISPATCH, RECEIVE)));
        actors.put("no roles", bearer(TestIdentities.accountWithoutRoles(jdbc)));
        actors.put("other organization", bearer(grant(otherOrg, "ORGANIZATION", otherOrg, READ, ADJUST, REQUEST, DISPATCH, RECEIVE)));

        // Opening stock at the central stock location, through the front door: 100 litres of milk at 50, and ghee in two batches.
        adjust(central, milk, null, "100", "50");
        adjust(central, ghee, gheeOld, "30", "400");
        adjust(central, ghee, gheeNew, "20", "420");
    }

    // ---------------------------------------------------------------- the owner's story

    @Test
    @DisplayName("a location asks a stock location, the stock location sends part, the location counts it in short: every unit is at one place all the way")
    void stagedRequestDispatchReceive() throws Exception {
        JsonNode requested = open("manager one", "REQUEST", central, shopOne, line(milk, null, "40"));
        String id = requested.get("id").stringValue();
        assertThat(requested.get("status").stringValue()).isEqualTo("REQUESTED");
        assertThat(requested.get("initiatedBy").stringValue()).isEqualTo("TO");
        assertThat(requested.get("transferNo").stringValue()).startsWith("TRF-");
        assertThat(requested.get("from").get("code").stringValue()).isEqualTo("CENTRAL");
        assertThat(requested.get("to").get("code").stringValue()).isEqualTo("ONE");
        assertThat(onHand(central, milk)).as("a request moves nothing").isEqualByComparingTo("100");

        JsonNode dispatched = act("central keeper", id, "dispatch", """
                {"lines":[{"lineNo":1,"quantity":30}]}""", 200);
        assertThat(dispatched.get("status").stringValue()).isEqualTo("DISPATCHED");
        assertThat(dispatched.get("lines").get(0).get("dispatchedQuantity").asDecimal()).isEqualByComparingTo("30");
        assertThat(dispatched.get("lines").get(0).get("unitCost").asDecimal()).isEqualByComparingTo("50");
        assertThat(onHand(central, milk)).isEqualByComparingTo("70");
        assertThat(onHand(transit, milk)).as("on the road, still stock").isEqualByComparingTo("30");
        assertThat(onHand(shopOne, milk)).isEqualByComparingTo("0");

        JsonNode received = act("manager one", id, "receive", """
                {"lines":[{"lineNo":1,"quantity":28}]}""", 200);
        assertThat(received.get("status").stringValue()).isEqualTo("RECEIVED");
        assertThat(received.get("lines").get(0).get("receivedQuantity").asDecimal()).isEqualByComparingTo("28");
        assertThat(received.get("lines").get(0).get("shortageQuantity").asDecimal()).isEqualByComparingTo("2");
        assertThat(onHand(shopOne, milk)).isEqualByComparingTo("28");
        assertThat(onHand(transit, milk)).as("the 2 missing litres were written off, not left on the road").isEqualByComparingTo("0");
        assertThat(onHand(central, milk)).isEqualByComparingTo("70");
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM inventory.stock_movement WHERE source_doc_id = ?::uuid
                  AND location_id = ? AND movement_type = 'ADJUSTMENT_OUT' AND reason_code = 'TRANSIT_LOSS'
                """, Integer.class, id, transit)).isEqualTo(1);
        assertThat(avgCost(shopOne, milk)).as("it arrived at the cost it left at").isEqualByComparingTo("50");

        // Each step names who did it: the stock location keeper sent it, the shop manager counted it in.
        assertThat(received.get("dispatchedBy").stringValue()).isNotBlank();
        assertThat(received.get("receivedBy").stringValue()).isNotBlank().isNotEqualTo(received.get("dispatchedBy").stringValue());
        assertThat(requested.get("dispatchedBy").isNull()).as("not sent yet, nobody to name").isTrue();

        assertReconciles(central, shopOne, transit);
    }

    @Test
    @DisplayName("business time runs forward: it cannot be sent before it was asked for, nor received before it was sent")
    void datesRunForward() throws Exception {
        JsonNode requested = open("manager one", "REQUEST", central, shopOne, line(milk, null, "10"));
        String id = requested.get("id").stringValue();
        String askedAt = requested.get("occurredAt").stringValue();
        // The database keeps microseconds; a nanosecond-precise value the test sends would otherwise round
        // up on the way in and look like it was "received before it was sent" half the time.
        java.time.Instant asked = java.time.Instant.parse(askedAt).truncatedTo(java.time.temporal.ChronoUnit.MICROS);

        MvcResult early = rawAct("central keeper", id, "dispatch", """
                {"occurredAt":"%s","lines":[{"lineNo":1,"quantity":10}]}""".formatted(asked.minusSeconds(60)));
        assertThat(early.getResponse().getStatus()).isEqualTo(400);
        assertThat(code(early)).isEqualTo("INVENTORY.TRANSFER_DATE_ORDER");
        assertThat(onHand(central, milk)).as("nothing moved").isEqualByComparingTo("100");

        java.time.Instant sent = asked.plusSeconds(3600);
        act("central keeper", id, "dispatch", """
                {"occurredAt":"%s","lines":[{"lineNo":1,"quantity":10}]}""".formatted(sent), 200);
        MvcResult tooEarly = rawAct("manager one", id, "receive", """
                {"occurredAt":"%s"}""".formatted(sent.minusSeconds(1)));
        assertThat(tooEarly.getResponse().getStatus()).isEqualTo(400);
        assertThat(code(tooEarly)).isEqualTo("INVENTORY.TRANSFER_DATE_ORDER");
        assertThat(onHand(transit, milk)).as("still on the road").isEqualByComparingTo("10");

        act("manager one", id, "receive", """
                {"occurredAt":"%s"}""".formatted(sent), 200);
        assertThat(onHand(shopOne, milk)).isEqualByComparingTo("10");
        assertReconciles(central, shopOne, transit);
    }

    @Test
    @DisplayName("a stock location can send without being asked; the location still confirms, and a receipt with no lines takes it all")
    void sendThenReceiveInFull() throws Exception {
        JsonNode sent = open("central keeper", "SEND", central, shopOne, line(milk, null, "10"));
        assertThat(sent.get("status").stringValue()).isEqualTo("DISPATCHED");
        assertThat(sent.get("initiatedBy").stringValue()).isEqualTo("FROM");
        assertThat(onHand(transit, milk)).isEqualByComparingTo("10");

        JsonNode received = act("manager one", sent.get("id").stringValue(), "receive", "{}", 200);

        assertThat(received.get("status").stringValue()).isEqualTo("RECEIVED");
        assertThat(onHand(shopOne, milk)).isEqualByComparingTo("10");
        assertReconciles(central, shopOne, transit);
    }

    @Test
    @DisplayName("stock moves between every pair of kinds: stock location to stock location, stock location to location, location to location, location to stock location")
    void everyPairOfKinds() throws Exception {
        move(central, cold, "10");      // stockLocation -> stockLocation (the manufacturing wing to the store, say)
        move(cold, shopOne, "6");       // stockLocation -> location
        move(shopOne, shopTwo, "4");    // location -> location
        move(shopTwo, central, "1");    // location -> stockLocation

        assertThat(onHand(central, milk)).isEqualByComparingTo("91");
        assertThat(onHand(cold, milk)).isEqualByComparingTo("4");
        assertThat(onHand(shopOne, milk)).isEqualByComparingTo("2");
        assertThat(onHand(shopTwo, milk)).isEqualByComparingTo("3");
        assertThat(onHand(transit, milk)).isEqualByComparingTo("0");
        assertReconciles(central, cold, shopOne, shopTwo, transit);
    }

    private void move(UUID from, UUID to, String quantity) throws Exception {
        JsonNode sent = open("admin", "SEND", from, to, line(milk, null, quantity));
        act("admin", sent.get("id").stringValue(), "receive", "{}", 200);
    }

    @Test
    @DisplayName("the instant transfer is the same document: numbered, received, with nothing left in transit")
    void instantTransferIsAReceivedDocument() throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/inventory/transfers")
                .header(HttpHeaders.AUTHORIZATION, actors.get("admin")).header("Idempotency-Key", key())
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"productId":"%s","quantity":12,"fromLocationId":"%s","toLocationId":"%s"}"""
                        .formatted(milk, central, shopOne))).andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        JsonNode body = json.readTree(result.getResponse().getContentAsString());
        JsonNode document = fetch("admin", body.get("transferId").stringValue());
        assertThat(document.get("status").stringValue()).isEqualTo("RECEIVED");
        assertThat(document.get("transferNo").stringValue()).isEqualTo(body.get("transferNo").stringValue());
        assertThat(onHand(shopOne, milk)).isEqualByComparingTo("12");
        assertThat(onHand(transit, milk)).isEqualByComparingTo("0");
        assertReconciles(central, shopOne, transit);
    }

    // ---------------------------------------------------------------- batches

    @Test
    @DisplayName("a batch-tracked product needs a batch by dispatch; one requested line may go out from two batches, never more than asked")
    void batchesAtDispatch() throws Exception {
        JsonNode requested = open("manager one", "REQUEST", central, shopOne, line(ghee, null, "20"));
        String id = requested.get("id").stringValue();

        MvcResult noBatch = rawAct("central keeper", id, "dispatch", """
                {"lines":[{"lineNo":1,"quantity":20}]}""");
        assertThat(noBatch.getResponse().getStatus()).isEqualTo(400);
        assertThat(code(noBatch)).isEqualTo("INVENTORY.BATCH_REQUIRED");

        MvcResult tooMuch = rawAct("central keeper", id, "dispatch", """
                {"lines":[{"lineNo":1,"batchId":"%s","quantity":15},{"lineNo":1,"batchId":"%s","quantity":6}]}"""
                .formatted(gheeOld, gheeNew));
        assertThat(tooMuch.getResponse().getStatus()).isEqualTo(409);
        assertThat(code(tooMuch)).isEqualTo("INVENTORY.TRANSFER_OVER_DISPATCH");
        assertThat(onHand(central, ghee, gheeOld)).as("a refused dispatch moves nothing").isEqualByComparingTo("30");

        JsonNode dispatched = act("central keeper", id, "dispatch", """
                {"lines":[{"lineNo":1,"batchId":"%s","quantity":12},{"lineNo":1,"batchId":"%s","quantity":8}]}"""
                .formatted(gheeOld, gheeNew), 200);
        assertThat(dispatched.get("lines")).hasSize(2);
        assertThat(onHand(central, ghee, gheeOld)).isEqualByComparingTo("18");
        assertThat(onHand(central, ghee, gheeNew)).isEqualByComparingTo("12");

        act("manager one", id, "receive", """
                {"lines":[{"lineNo":1,"quantity":12},{"lineNo":2,"quantity":8}]}""", 200);
        assertThat(onHand(shopOne, ghee, gheeOld)).isEqualByComparingTo("12");
        assertThat(onHand(shopOne, ghee, gheeNew)).isEqualByComparingTo("8");
        assertThat(onHand(transit, ghee, gheeOld)).isEqualByComparingTo("0");
    }

    // ---------------------------------------------------------------- states

    @Test
    @DisplayName("a refused request, a withdrawn one, and every move that is no longer allowed")
    void stateMachine() throws Exception {
        String rejected = open("manager one", "REQUEST", central, shopOne, line(milk, null, "5")).get("id").stringValue();
        assertThat(act("central keeper", rejected, "reject", null, 200).get("status").stringValue()).isEqualTo("REJECTED");
        assertThat(code(rawAct("central keeper", rejected, "dispatch", "{\"lines\":[{\"lineNo\":1,\"quantity\":1}]}")))
                .isEqualTo("INVENTORY.TRANSFER_NOT_REQUESTED");

        String withdrawn = open("manager one", "REQUEST", central, shopOne, line(milk, null, "5")).get("id").stringValue();
        assertThat(act("manager one", withdrawn, "cancel", null, 200).get("status").stringValue()).isEqualTo("CANCELLED");

        String live = open("manager one", "REQUEST", central, shopOne, line(milk, null, "5")).get("id").stringValue();
        assertThat(code(rawAct("manager one", live, "receive", null))).as("nothing to receive yet")
                .isEqualTo("INVENTORY.TRANSFER_NOT_DISPATCHED");
        act("central keeper", live, "dispatch", "{\"lines\":[{\"lineNo\":1,\"quantity\":5}]}", 200);
        assertThat(code(rawAct("central keeper", live, "dispatch", "{\"lines\":[{\"lineNo\":1,\"quantity\":5}]}")))
                .as("dispatched twice").isEqualTo("INVENTORY.TRANSFER_NOT_REQUESTED");
        assertThat(code(rawAct("manager one", live, "cancel", null))).as("too late to withdraw")
                .isEqualTo("INVENTORY.TRANSFER_NOT_REQUESTED");
        assertThat(code(rawAct("manager one", live, "receive", "{\"lines\":[{\"lineNo\":1,\"quantity\":6}]}")))
                .as("more than was sent").isEqualTo("INVENTORY.TRANSFER_OVER_RECEIPT");
        assertThat(code(rawAct("manager one", live, "receive", "{\"lines\":[{\"lineNo\":9,\"quantity\":1}]}")))
                .as("a line that was not dispatched").isEqualTo("INVENTORY.TRANSFER_RECEIPT_MISMATCH");
        act("manager one", live, "receive", "{}", 200);
        assertThat(code(rawAct("manager one", live, "receive", "{}"))).as("received twice")
                .isEqualTo("INVENTORY.TRANSFER_NOT_DISPATCHED");
        assertThat(onHand(shopOne, milk)).isEqualByComparingTo("5");
    }

    @Test
    @DisplayName("dispatch cannot send what the sender does not have; the request stays a request")
    void insufficientStock() throws Exception {
        String id = open("manager one", "REQUEST", central, shopOne, line(milk, null, "500")).get("id").stringValue();

        MvcResult result = rawAct("central keeper", id, "dispatch", "{\"lines\":[{\"lineNo\":1,\"quantity\":500}]}");

        assertThat(result.getResponse().getStatus()).isEqualTo(409);
        assertThat(code(result)).isEqualTo("INVENTORY.INSUFFICIENT_STOCK");
        assertThat(fetch("admin", id).get("status").stringValue()).isEqualTo("REQUESTED");
        assertThat(onHand(central, milk)).isEqualByComparingTo("100");
    }

    @Test
    @DisplayName("stock held for a confirmed order is not the sender's to send: a transfer can take only what is not reserved")
    void reservedStockStaysPut() throws Exception {
        // 80 of the 100 litres are held for a sales order (the row and the balance, as the reservation code leaves them).
        jdbc.update("""
                INSERT INTO inventory.stock_reservation
                    (location_id, product_id, quantity, source_doc_type, source_doc_id, source_doc_line_id, expires_at)
                VALUES (?, ?, 80, 'SALES_ORDER', ?, ?, now() + interval '3 days')
                """, central, milk, UUID.randomUUID(), UUID.randomUUID());
        jdbc.update("UPDATE inventory.stock_balance SET quantity_reserved = 80 WHERE location_id = ? AND product_id = ?",
                central, milk);
        String id = open("manager one", "REQUEST", central, shopOne, line(milk, null, "40")).get("id").stringValue();

        MvcResult tooMuch = rawAct("central keeper", id, "dispatch", "{\"lines\":[{\"lineNo\":1,\"quantity\":40}]}");
        assertThat(tooMuch.getResponse().getStatus()).isEqualTo(409);
        assertThat(code(tooMuch)).isEqualTo("INVENTORY.INSUFFICIENT_STOCK");
        assertThat(onHand(central, milk)).as("nothing left the stockLocation").isEqualByComparingTo("100");

        JsonNode partly = act("central keeper", id, "dispatch", "{\"lines\":[{\"lineNo\":1,\"quantity\":20}]}", 200);
        assertThat(partly.get("lines").get(0).get("dispatchedQuantity").asDecimal()).isEqualByComparingTo("20");
        assertThat(onHand(central, milk)).as("the 80 held litres are still there").isEqualByComparingTo("80");
    }

    @Test
    @DisplayName("same place twice, an archived place, the system transit stock location and another organization's place are all refused")
    void impossibleEnds() throws Exception {
        assertThat(code(rawOpen("admin", "SEND", central, central, line(milk, null, "1"))))
                .isEqualTo("INVENTORY.SAME_LOCATION_TRANSFER");
        MvcResult archived = rawOpen("admin", "REQUEST", central, closedShop, line(milk, null, "1"));
        assertThat(archived.getResponse().getStatus()).isEqualTo(409);
        assertThat(code(archived)).isEqualTo("INVENTORY.LOCATION_INACTIVE");
        assertThat(code(rawOpen("admin", "REQUEST", transit, shopOne, line(milk, null, "1"))))
                .as("the system place is never an end").isEqualTo("INVENTORY.LOCATION_INACTIVE");
        MvcResult foreign = rawOpen("admin", "REQUEST", foreignShop, shopOne, line(milk, null, "1"));
        assertThat(foreign.getResponse().getStatus()).as("another organization's place does not exist for you").isEqualTo(404);
        assertThat(code(foreign)).isEqualTo("INVENTORY.LOCATION_NOT_FOUND");
        assertThat(rawOpen("admin", "REQUEST", UUID.randomUUID(), shopOne, line(milk, null, "1")).getResponse().getStatus())
                .isEqualTo(404);
    }

    // ---------------------------------------------------------------- who may do what, where

    @Test
    @DisplayName("every actor against every step: a role reaches only the places it holds, and the other end of a request need not be held")
    void accessMatrix() throws Exception {
        // REQUEST central -> shop one: needs TRANSFER_REQUEST at shop one (the receiving end).
        Map<String, Integer> request = new LinkedHashMap<>();
        request.put("admin", 201);
        request.put("manager one", 201);         // holds nothing at the central stockLocation — and need not
        request.put("requester one", 201);       // only TRANSFER_REQUEST, no READ: asking is enough
        request.put("manager two", 404);         // a location role at another location
        request.put("central keeper", 404);      // no grant at shop one: it does not exist for them
        request.put("no roles", 404);
        request.put("other organization", 404);
        Map<String, Integer> actual = new LinkedHashMap<>();
        for (String actor : request.keySet()) {
            actual.put(actor, rawOpen(actor, "REQUEST", central, shopOne, line(milk, null, "1")).getResponse().getStatus());
        }
        assertThat(actual).isEqualTo(request);

        // DISPATCH of a live request: needs TRANSFER_DISPATCH at the sender (central).
        Map<String, Integer> dispatch = new LinkedHashMap<>();
        dispatch.put("manager one", 404);        // can see the transfer (it is theirs) but not the central stockLocation
        dispatch.put("manager two", 404);        // cannot see the transfer at all
        dispatch.put("cold keeper", 404);        // a stockLocation role at the wrong stockLocation
        dispatch.put("no roles", 404);
        dispatch.put("other organization", 404);
        for (Map.Entry<String, Integer> row : dispatch.entrySet()) {
            String id = open("admin", "REQUEST", central, shopOne, line(milk, null, "1")).get("id").stringValue();
            assertThat(rawAct(row.getKey(), id, "dispatch", "{\"lines\":[{\"lineNo\":1,\"quantity\":1}]}").getResponse().getStatus())
                    .as("dispatch by " + row.getKey()).isEqualTo(row.getValue());
            assertThat(fetch("admin", id).get("status").stringValue()).as("untouched by " + row.getKey()).isEqualTo("REQUESTED");
        }

        // RECEIVE of a dispatched transfer: needs TRANSFER_RECEIVE at the receiver (shop one).
        String sent = open("central keeper", "SEND", central, shopOne, line(milk, null, "2")).get("id").stringValue();
        assertThat(rawAct("central keeper", sent, "receive", "{}").getResponse().getStatus())
                .as("the sender cannot confirm arrival at the receiver").isEqualTo(404);
        assertThat(rawAct("manager two", sent, "receive", "{}").getResponse().getStatus()).isEqualTo(404);
        assertThat(rawAct("requester one", sent, "receive", "{}").getResponse().getStatus())
                .as("can see it (they may request at shop one) but holds no RECEIVE").isEqualTo(403);
        assertThat(rawAct("manager one", sent, "receive", "{}").getResponse().getStatus()).isEqualTo(200);

        // SEND needs TRANSFER_DISPATCH at the sender.
        assertThat(rawOpen("manager one", "SEND", central, shopOne, line(milk, null, "1")).getResponse().getStatus())
                .as("a location manager cannot push a stockLocation's stock").isEqualTo(404);
        assertThat(rawOpen("central keeper", "SEND", central, shopOne, line(milk, null, "1")).getResponse().getStatus())
                .isEqualTo(201);

        // REJECT needs DISPATCH at the sender; CANCEL needs REQUEST at the receiver.
        String live = open("manager one", "REQUEST", central, shopOne, line(milk, null, "1")).get("id").stringValue();
        assertThat(rawAct("manager one", live, "reject", null).getResponse().getStatus()).as("the asker cannot refuse their own ask").isEqualTo(404);
        assertThat(rawAct("central keeper", live, "cancel", null).getResponse().getStatus()).as("the sender cannot withdraw it").isEqualTo(404);
        assertThat(rawAct("manager one", live, "cancel", null).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    @DisplayName("a role with READ but not the action gets 403; with nothing at the place, 404 — the same 404 an unknown id gets")
    void forbiddenVersusNotFound() throws Exception {
        UUID readerAccount = grant(org, "LOCATION", shopOne, READ);
        actors.put("reader one", bearer(readerAccount));

        assertThat(rawOpen("reader one", "REQUEST", central, shopOne, line(milk, null, "1")).getResponse().getStatus())
                .as("sees shop one, may not ask for stock").isEqualTo(403);
        String missing = code(rawAct("admin", UUID.randomUUID().toString(), "dispatch", "{\"lines\":[{\"lineNo\":1,\"quantity\":1}]}"));
        String hidden = code(rawAct("manager two", open("admin", "REQUEST", central, shopOne, line(milk, null, "1")).get("id").stringValue(),
                "dispatch", "{\"lines\":[{\"lineNo\":1,\"quantity\":1}]}"));
        assertThat(hidden).as("a real transfer you may not see answers like one that does not exist")
                .isEqualTo(missing).isEqualTo("INVENTORY.TRANSFER_NOT_FOUND");
    }

    @Test
    @DisplayName("reading and listing: both ends see a transfer, nobody else does, and a list holds only what the caller may see")
    void visibility() throws Exception {
        String one = open("manager one", "REQUEST", central, shopOne, line(milk, null, "1")).get("id").stringValue();
        String two = open("manager two", "REQUEST", cold, shopTwo, line(milk, null, "1")).get("id").stringValue();

        assertThat(status("manager one", "/api/v1/stock-transfers/" + one)).isEqualTo(200);
        assertThat(status("central keeper", "/api/v1/stock-transfers/" + one)).as("the sending end").isEqualTo(200);
        assertThat(status("requester one", "/api/v1/stock-transfers/" + one)).as("REQUEST alone is enough to see it").isEqualTo(200);
        assertThat(status("manager two", "/api/v1/stock-transfers/" + one)).isEqualTo(404);
        assertThat(status("cold keeper", "/api/v1/stock-transfers/" + one)).isEqualTo(404);
        assertThat(status("other organization", "/api/v1/stock-transfers/" + one)).isEqualTo(404);

        assertThat(listIds("admin")).contains(one, two);
        assertThat(listIds("manager one")).containsExactly(one);
        assertThat(listIds("central keeper")).containsExactly(one);
        assertThat(listIds("cold keeper")).containsExactly(two);
        assertThat(listIds("no roles")).isEmpty();
        assertThat(listIds("other organization")).isEmpty();
        // Filters combine with scope, never widen it.
        assertThat(listIds("manager one", "toLocationId", shopTwo.toString())).isEmpty();
        assertThat(listIds("admin", "toLocationId", shopTwo.toString())).containsExactly(two);
        assertThat(listIds("admin", "status", "CANCELLED")).isEmpty();
    }

    // ---------------------------------------------------------------- picker and availability

    @Test
    @DisplayName("the picker: who may ask sees every place to ask; a reader sees only their own; nobody sees the system place or another organization")
    void picker() throws Exception {
        assertThat(codes("manager one")).as("a location manager must be able to choose the stockLocation to ask")
                .containsExactly("CENTRAL", "COLD", "ONE", "TWO").doesNotContain("SYS-TRANSIT", "OLD");
        assertThat(codes("admin")).as("archived places are not offered").containsExactly("CENTRAL", "COLD", "ONE", "TWO");
        assertThat(codes("central keeper")).as("holds a grant at one stockLocation only").containsExactly("CENTRAL");
        assertThat(codes("no roles")).isEmpty();
        assertThat(codes("other organization")).as("another organization's caller asking about this one").isEmpty();
        assertThat(codes("manager one", "q", "col")).containsExactly("COLD");
    }

    @Test
    @DisplayName("availability: per place, only what could be issued — a blocked batch does not count, a place with nothing is left out")
    void availability() throws Exception {
        adjust(shopTwo, milk, null, "7", "50");
        jdbc.update("UPDATE inventory.batch SET status = 'BLOCKED' WHERE id = ?", gheeNew);

        JsonNode milkRows = availability("manager one", milk);
        Map<String, BigDecimal> byCode = new LinkedHashMap<>();
        milkRows.forEach(row -> byCode.put(row.get("location").get("code").stringValue(), row.get("available").asDecimal()));
        assertThat(byCode).containsOnlyKeys("CENTRAL", "TWO");
        assertThat(byCode.get("CENTRAL")).isEqualByComparingTo("100");

        JsonNode gheeRows = availability("manager one", ghee);
        assertThat(gheeRows).hasSize(1);
        assertThat(gheeRows.get(0).get("available").asDecimal()).as("the blocked batch's 20 are not on offer").isEqualByComparingTo("30");
        assertThat(gheeRows.get(0).get("onHand").asDecimal()).isEqualByComparingTo("30");

        assertThat(availability("no roles", milk)).isEmpty();
        assertThat(availability("other organization", milk)).isEmpty();
    }

    // ---------------------------------------------------------------- replay and races

    @Test
    @DisplayName("a replayed command returns the first answer and moves nothing twice; the same key with a different body is refused")
    void idempotency() throws Exception {
        String openKey = key();
        String body = openBody("REQUEST", central, shopOne, line(milk, null, "10"));
        String first = send("manager one", "/api/v1/stock-transfers", openKey, body).getResponse().getContentAsString();
        String replay = send("manager one", "/api/v1/stock-transfers", openKey, body).getResponse().getContentAsString();
        assertThat(replay).isEqualTo(first);
        String id = json.readTree(first).get("id").stringValue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM inventory.stock_transfer WHERE organization_id = ?", Integer.class, org)).isEqualTo(1);
        assertThat(send("manager one", "/api/v1/stock-transfers", openKey,
                openBody("REQUEST", central, shopOne, line(milk, null, "11"))).getResponse().getStatus()).isEqualTo(409);

        String dispatchKey = key();
        String dispatchBody = "{\"lines\":[{\"lineNo\":1,\"quantity\":10}]}";
        send("central keeper", "/api/v1/stock-transfers/" + id + "/dispatch", dispatchKey, dispatchBody);
        MvcResult again = send("central keeper", "/api/v1/stock-transfers/" + id + "/dispatch", dispatchKey, dispatchBody);
        assertThat(again.getResponse().getStatus()).as("the stored answer, not a NOT_REQUESTED refusal").isEqualTo(200);
        assertThat(onHand(central, milk)).as("sent once").isEqualByComparingTo("90");
        assertThat(onHand(transit, milk)).isEqualByComparingTo("10");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM inventory.stock_movement WHERE source_doc_id = ?::uuid", Integer.class, id))
                .as("one out and one in, not two of each").isEqualTo(2);
    }

    @Test
    @DisplayName("two people dispatch the last stock at once: one wins, the other is told there is not enough, stock never goes negative")
    void concurrentDispatchesOfTheLastStock() throws Exception {
        String a = open("manager one", "REQUEST", central, shopOne, line(milk, null, "80")).get("id").stringValue();
        String b = open("manager two", "REQUEST", central, shopTwo, line(milk, null, "80")).get("id").stringValue();

        List<MvcResult> results = race(
                () -> rawAct("central keeper", a, "dispatch", "{\"lines\":[{\"lineNo\":1,\"quantity\":80}]}"),
                () -> rawAct("central keeper", b, "dispatch", "{\"lines\":[{\"lineNo\":1,\"quantity\":80}]}"));

        List<Integer> statuses = results.stream().map(r -> r.getResponse().getStatus()).sorted().toList();
        assertThat(statuses).containsExactly(200, 409);
        assertThat(results.stream().filter(r -> r.getResponse().getStatus() == 409).map(this::code).findFirst().orElseThrow())
                .isEqualTo("INVENTORY.INSUFFICIENT_STOCK");
        assertThat(onHand(central, milk)).isEqualByComparingTo("20");
        assertThat(onHand(transit, milk)).isEqualByComparingTo("80");
        assertReconciles(central, transit);
    }

    @Test
    @DisplayName("one transfer dispatched twice at once, with different keys: one wins, the other finds it already dispatched")
    void concurrentDoubleDispatch() throws Exception {
        String id = open("manager one", "REQUEST", central, shopOne, line(milk, null, "10")).get("id").stringValue();

        List<MvcResult> results = race(
                () -> rawAct("central keeper", id, "dispatch", "{\"lines\":[{\"lineNo\":1,\"quantity\":10}]}"),
                () -> rawAct("admin", id, "dispatch", "{\"lines\":[{\"lineNo\":1,\"quantity\":10}]}"));

        assertThat(results.stream().map(r -> r.getResponse().getStatus()).sorted().toList()).containsExactly(200, 409);
        assertThat(onHand(central, milk)).as("sent once").isEqualByComparingTo("90");
        assertThat(onHand(transit, milk)).isEqualByComparingTo("10");
    }

    @Test
    @DisplayName("a send racing a request for the last unit at the same stock location never drives it negative")
    void concurrentSendAndInstantTransfer() throws Exception {
        List<MvcResult> results = race(
                () -> rawOpen("central keeper", "SEND", central, shopOne, line(milk, null, "70")),
                () -> rawOpen("admin", "SEND", central, shopTwo, line(milk, null, "70")));

        assertThat(results.stream().map(r -> r.getResponse().getStatus()).sorted().toList()).containsExactly(201, 409);
        assertThat(onHand(central, milk)).isEqualByComparingTo("30");
    }

    // ---------------------------------------------------------------- helpers

    private List<MvcResult> race(java.util.concurrent.Callable<MvcResult> first, java.util.concurrent.Callable<MvcResult> second)
            throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<MvcResult>> futures = new ArrayList<>();
            for (java.util.concurrent.Callable<MvcResult> task : List.of(first, second)) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return task.call();
                }));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            List<MvcResult> results = new ArrayList<>();
            for (Future<MvcResult> future : futures) {
                results.add(future.get(20, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private UUID insert(String sql, Object... args) {
        return jdbc.queryForObject(sql + " RETURNING id", UUID.class, args);
    }

    private UUID grant(UUID accountOrg, String scopeType, UUID scopeId, String... permissions) {
        UUID account = TestIdentities.account(jdbc, "actor", accountOrg);
        UUID role = TestIdentities.role(jdbc, "TRF", "Transfer role", accountOrg, permissions);
        TestIdentities.assign(jdbc, account, role, scopeType, scopeId);
        return account;
    }

    private String bearer(UUID account) {
        return "Bearer " + tokens.issue(PrincipalType.STAFF, account);
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }

    private static String line(UUID product, UUID batch, String quantity) {
        return "{\"productId\":\"%s\"%s,\"quantity\":%s}".formatted(product,
                batch == null ? "" : ",\"batchId\":\"" + batch + "\"", quantity);
    }

    private static String openBody(String mode, UUID from, UUID to, String... lines) {
        return "{\"mode\":\"%s\",\"fromLocationId\":\"%s\",\"toLocationId\":\"%s\",\"lines\":[%s]}"
                .formatted(mode, from, to, String.join(",", lines));
    }

    private MvcResult send(String actor, String path, String idempotencyKey, String body) throws Exception {
        MockHttpServletRequestBuilder request = post(path).header(HttpHeaders.AUTHORIZATION, actors.get(actor))
                .header("Idempotency-Key", idempotencyKey);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mvc.perform(request).andReturn();
    }

    private MvcResult rawOpen(String actor, String mode, UUID from, UUID to, String... lines) throws Exception {
        return send(actor, "/api/v1/stock-transfers", key(), openBody(mode, from, to, lines));
    }

    private JsonNode open(String actor, String mode, UUID from, UUID to, String... lines) throws Exception {
        MvcResult result = rawOpen(actor, mode, from, to, lines);
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(201);
        return json.readTree(result.getResponse().getContentAsString());
    }

    private MvcResult rawAct(String actor, String id, String step, String body) throws Exception {
        return send(actor, "/api/v1/stock-transfers/" + id + "/" + step, key(), body);
    }

    private JsonNode act(String actor, String id, String step, String body, int expected) throws Exception {
        MvcResult result = rawAct(actor, id, step, body);
        assertThat(result.getResponse().getStatus()).as(step + ": " + result.getResponse().getContentAsString()).isEqualTo(expected);
        return json.readTree(result.getResponse().getContentAsString());
    }

    private String code(MvcResult result) {
        try {
            return json.readTree(result.getResponse().getContentAsString()).path("code").stringValue();
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    private int status(String actor, String path) throws Exception {
        return mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, actors.get(actor))).andReturn().getResponse().getStatus();
    }

    private JsonNode fetch(String actor, String id) throws Exception {
        MvcResult result = mvc.perform(get("/api/v1/stock-transfers/" + id)
                .header(HttpHeaders.AUTHORIZATION, actors.get(actor))).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return json.readTree(result.getResponse().getContentAsString());
    }

    private List<String> listIds(String actor, String... filters) throws Exception {
        MockHttpServletRequestBuilder request = get("/api/v1/stock-transfers").header(HttpHeaders.AUTHORIZATION, actors.get(actor))
                .param("organizationId", org.toString()).param("limit", "200");
        for (int i = 0; i < filters.length; i += 2) {
            request.param(filters[i], filters[i + 1]);
        }
        MvcResult result = mvc.perform(request).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        List<String> ids = new ArrayList<>();
        json.readTree(result.getResponse().getContentAsString()).get("items").forEach(item -> ids.add(item.get("id").stringValue()));
        return ids;
    }

    private List<String> codes(String actor, String... filters) throws Exception {
        MockHttpServletRequestBuilder request = get("/api/v1/inventory/locations").header(HttpHeaders.AUTHORIZATION, actors.get(actor))
                .param("organizationId", org.toString());
        for (int i = 0; i < filters.length; i += 2) {
            request.param(filters[i], filters[i + 1]);
        }
        MvcResult result = mvc.perform(request).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        List<String> codes = new ArrayList<>();
        json.readTree(result.getResponse().getContentAsString()).forEach(item -> codes.add(item.get("code").stringValue()));
        return codes;
    }

    private JsonNode availability(String actor, UUID product) throws Exception {
        MvcResult result = mvc.perform(get("/api/v1/inventory/availability").header(HttpHeaders.AUTHORIZATION, actors.get(actor))
                .param("organizationId", org.toString()).param("productId", product.toString())).andReturn();
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(200);
        return json.readTree(result.getResponse().getContentAsString());
    }

    private void adjust(UUID place, UUID product, UUID batch, String quantity, String cost) throws Exception {
        MvcResult result = send("admin", "/api/v1/inventory/adjustments", key(), """
                {"locationId":"%s","productId":"%s"%s,"quantity":%s,"unitCost":%s,"reasonCode":"OPENING_BALANCE"}"""
                .formatted(place, product, batch == null ? "" : ",\"batchId\":\"" + batch + "\"", quantity, cost));
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(201);
    }

    private BigDecimal onHand(UUID place, UUID product) {
        return onHand(place, product, NIL_BATCH);
    }

    private BigDecimal onHand(UUID place, UUID product, UUID batch) {
        List<BigDecimal> rows = jdbc.queryForList(
                "SELECT quantity_on_hand FROM inventory.stock_balance WHERE location_id = ? AND product_id = ? AND batch_id = ?",
                BigDecimal.class, place, product, batch == null ? NIL_BATCH : batch);
        return rows.isEmpty() ? BigDecimal.ZERO : rows.getFirst();
    }

    private BigDecimal avgCost(UUID place, UUID product) {
        return jdbc.queryForObject("SELECT avg_unit_cost FROM inventory.stock_balance WHERE location_id = ? AND product_id = ?",
                BigDecimal.class, place, product);
    }

    /** Test 2: the balances are exactly the replay of the movements, at every place the test touched. */
    private void assertReconciles(UUID... places) {
        for (UUID place : places) {
            List<Map<String, Object>> replayed = jdbc.queryForList("""
                    SELECT product_id, batch_id, SUM(quantity) AS total FROM inventory.stock_movement
                    WHERE location_id = ? GROUP BY product_id, batch_id""", place);
            for (Map<String, Object> row : replayed) {
                BigDecimal stored = onHand(place, (UUID) row.get("product_id"), (UUID) row.get("batch_id"));
                assertThat(stored).as("balance at " + place + " for " + row.get("product_id"))
                        .isEqualByComparingTo((BigDecimal) row.get("total"));
            }
        }
    }
}
