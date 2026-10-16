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
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Core plan 26: the stock movements {@code inventory} owns reach the general ledger, in the same transaction.
 * Every row of the policy table is posted through the real endpoint and read back from raw SQL, so the books are
 * asserted against rows the code under test did not shape. The last test is the tenth must-have: the value in the stock
 * ledger equals the balance of the Inventory account.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("stock adjustments in the general ledger")
class StockAdjustmentLedgerIT extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;

    private UUID org;
    private UUID unit;
    private UUID shop;
    private UUID product;
    private String bearer;

    @BeforeEach
    void seed() {
        bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
        org = TestIdentities.organization(jdbc, "SAL");
        TestIdentities.withBooks(jdbc, org);
        TestIdentities.transitLocation(jdbc, org);
        unit = TestIdentities.orgUnit(jdbc, org, "U", null);
        shop = TestIdentities.location(jdbc, org, "SH", null, unit, "STORE", "HOLD_STOCK", "SELL", "RECEIVE");
        product = product(org);
    }

    private UUID product(UUID organization) {
        UUID uom = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre') RETURNING id",
                UUID.class, UniqueCode.of("L"));
        return jdbc.queryForObject("""
                INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, 'Milk', ?) RETURNING id
                """, UUID.class, organization, UniqueCode.of("MILK"), uom);
    }

    // ------------------------------------------------------------------ the table

    @Test
    @DisplayName("an opening balance debits Inventory and credits Opening Balance Equity, tagged with the place and its unit")
    void openingBalance() throws Exception {
        assertThat(adjust(shop, "10", "20", "OPENING_BALANCE").getResponse().getStatus()).isEqualTo(201);

        List<Map<String, Object>> lines = entryLines("STOCK_ADJUSTMENT");
        assertThat(lines).hasSize(2);
        assertThat(lines.get(0)).containsEntry("role", "INVENTORY");
        assertThat((BigDecimal) lines.get(0).get("debit")).isEqualByComparingTo("200");
        assertThat(lines.get(1)).containsEntry("role", "OPENING_BALANCE_EQUITY");
        assertThat((BigDecimal) lines.get(1).get("credit")).isEqualByComparingTo("200");
        assertThat(lines).allSatisfy(line -> {
            assertThat(line.get("location_id")).isEqualTo(shop);
            assertThat(line.get("org_unit_id")).isEqualTo(unit);
        });
    }

    @Test
    @DisplayName("stock found on a recount debits Inventory and credits Inventory Gain")
    void gain() throws Exception {
        adjust(shop, "10", "20", "OPENING_BALANCE");
        assertThat(adjust(shop, "3", "20", "RECOUNT").getResponse().getStatus()).isEqualTo(201);

        List<Map<String, Object>> lines = entryLines("STOCK_ADJUSTMENT");
        assertThat(lines).hasSize(4);
        assertThat(lines.get(2)).containsEntry("role", "INVENTORY");
        assertThat(lines.get(3)).containsEntry("role", "INVENTORY_GAIN");
        assertThat((BigDecimal) lines.get(3).get("credit")).isEqualByComparingTo("60");
    }

    @Test
    @DisplayName("stock lost is valued at the moving average and debits Inventory Loss")
    void loss() throws Exception {
        adjust(shop, "10", "20", "OPENING_BALANCE");
        assertThat(adjust(shop, "-4", "999", "WASTAGE").getResponse().getStatus()).isEqualTo(201);

        List<Map<String, Object>> lines = entryLines("STOCK_ADJUSTMENT");
        assertThat(lines.get(2)).containsEntry("role", "INVENTORY_LOSS");
        assertThat((BigDecimal) lines.get(2).get("debit")).as("4 litres at the average of 20, not the 999 sent").isEqualByComparingTo("80");
        assertThat(lines.get(3)).containsEntry("role", "INVENTORY");
        assertThat((BigDecimal) lines.get(3).get("credit")).isEqualByComparingTo("80");
    }

    @Test
    @DisplayName("a zero-value adjustment posts nothing - but a closed period still refuses it")
    void zeroValue() throws Exception {
        assertThat(adjust(shop, "5", "0", "OPENING_BALANCE").getResponse().getStatus()).isEqualTo(201);
        assertThat(entryLines("STOCK_ADJUSTMENT")).isEmpty();

        jdbc.update("UPDATE accounting.fiscal_period SET status = 'CLOSED' WHERE fiscal_year_id IN "
                + "(SELECT id FROM accounting.fiscal_year WHERE organization_id = ?)", org);
        MvcResult refused = adjust(shop, "5", "0", "OPENING_BALANCE");
        assertThat(refused.getResponse().getStatus()).isGreaterThanOrEqualTo(400);
        assertThat(code(refused)).isEqualTo("ACCOUNTING.PERIOD_CLOSED");
    }

    // ------------------------------------------------------------------ refusals leave nothing behind

    @Test
    @DisplayName("a closed period refuses the adjustment and writes no movement and no balance (test 8)")
    void closedPeriod() throws Exception {
        jdbc.update("UPDATE accounting.fiscal_period SET status = 'CLOSED' WHERE fiscal_year_id IN "
                + "(SELECT id FROM accounting.fiscal_year WHERE organization_id = ?)", org);

        MvcResult refused = adjust(shop, "10", "20", "OPENING_BALANCE");
        assertThat(code(refused)).isEqualTo("ACCOUNTING.PERIOD_CLOSED");
        assertNothingWritten();
    }

    @Test
    @DisplayName("an unmapped account role is refused naming the role, and the stock does not move")
    void missingRole() throws Exception {
        jdbc.update("UPDATE accounting.account SET role = NULL WHERE organization_id = ? AND role = 'INVENTORY_LOSS'", org);
        assertThat(adjust(shop, "10", "20", "OPENING_BALANCE").getResponse().getStatus()).isEqualTo(201);

        MvcResult refused = adjust(shop, "-1", "0", "WASTAGE");
        assertThat(refused.getResponse().getStatus()).isEqualTo(409);
        assertThat(code(refused)).isEqualTo("ACCOUNTING.ACCOUNT_ROLE_NOT_MAPPED");
        assertThat(json.readTree(refused.getResponse().getContentAsString()).toString()).contains("INVENTORY_LOSS");
        assertThat(onHand(shop)).as("the failed adjustment rolled back").isEqualByComparingTo("10");
        assertThat(movements()).isEqualTo(1);
    }

    @Test
    @DisplayName("a retried request with the same key posts one entry, not two (test 5)")
    void replay() throws Exception {
        String key = UUID.randomUUID().toString();
        assertThat(adjust(shop, "10", "20", "OPENING_BALANCE", key).getResponse().getStatus()).isEqualTo(201);
        assertThat(adjust(shop, "10", "20", "OPENING_BALANCE", key).getResponse().getStatus()).isEqualTo(201);

        assertThat(entryLines("STOCK_ADJUSTMENT")).hasSize(2);
        assertThat(movements()).isEqualTo(1);
    }

    @Test
    @DisplayName("the generic journal reversal refuses an adjustment entry - the stock would not unwind")
    void notReversibleThroughTheJournal() throws Exception {
        adjust(shop, "10", "20", "OPENING_BALANCE");
        UUID entry = jdbc.queryForObject("SELECT id FROM accounting.journal_entry WHERE organization_id = ? "
                + "AND source_doc_type = 'STOCK_ADJUSTMENT'", UUID.class, org);

        MvcResult refused = mvc.perform(post("/api/v1/journal-entries/" + entry + "/reverse")
                .header(HttpHeaders.AUTHORIZATION, bearer).header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content("{\"occurredAt\":\"2026-10-20T10:00:00Z\"}")).andReturn();
        assertThat(code(refused)).isEqualTo("ACCOUNTING.ENTRY_OWNED_BY_DOCUMENT");
    }

    // ------------------------------------------------------------------ transit loss and the tenth test

    @Test
    @DisplayName("TRANSIT_LOSS cannot be recorded as an ordinary adjustment - it would be booked for a transfer that does not exist")
    void transitLossIsNotAnAdjustmentReason() throws Exception {
        adjust(shop, "10", "20", "OPENING_BALANCE");
        MvcResult refused = adjust(shop, "-3", "0", "TRANSIT_LOSS");
        assertThat(refused.getResponse().getStatus()).isGreaterThanOrEqualTo(400);
        assertThat(code(refused)).isEqualTo("INVENTORY.ADJUSTMENT_REASON_INVALID_FOR_DIRECTION");
        assertThat(entryLines("TRANSIT_LOSS")).isEmpty();
        assertThat(onHand(shop)).isEqualByComparingTo("10");
    }

    @Test
    @DisplayName("a transfer received short books the loss at the receiver's place AND org unit, for the right amount, not reversible, and a closed period refuses it")
    void transitLossBooks() throws Exception {
        UUID warehouse = TestIdentities.location(jdbc, org, "WH", null, null, "WAREHOUSE", "HOLD_STOCK", "RECEIVE");
        adjust(warehouse, "20", "30", "OPENING_BALANCE");
        String sent = send("/api/v1/stock-transfers", """
                {"mode":"SEND","fromLocationId":"%s","toLocationId":"%s",
                 "lines":[{"productId":"%s","quantity":10}]}""".formatted(warehouse, shop, product));
        String id = json.readTree(sent).get("id").stringValue();

        // A closed period refuses the receipt as a whole: nothing is received, nothing is written off.
        jdbc.update("UPDATE accounting.fiscal_period SET status = 'CLOSED' WHERE fiscal_year_id IN "
                + "(SELECT id FROM accounting.fiscal_year WHERE organization_id = ?)", org);
        MvcResult closed = mvc.perform(post("/api/v1/stock-transfers/" + id + "/receive")
                .header(HttpHeaders.AUTHORIZATION, bearer).header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content("{\"lines\":[{\"lineNo\":1,\"quantity\":6}]}")).andReturn();
        assertThat(code(closed)).isEqualTo("ACCOUNTING.PERIOD_CLOSED");
        assertThat(onHand(shop)).isEqualByComparingTo("0");
        assertThat(entryLines("TRANSIT_LOSS")).isEmpty();

        jdbc.update("UPDATE accounting.fiscal_period SET status = 'OPEN' WHERE fiscal_year_id IN "
                + "(SELECT id FROM accounting.fiscal_year WHERE organization_id = ?)", org);
        send("/api/v1/stock-transfers/" + id + "/receive", "{\"lines\":[{\"lineNo\":1,\"quantity\":6}]}");

        List<Map<String, Object>> lines = entryLines("TRANSIT_LOSS");
        assertThat(lines).hasSize(2);
        assertThat(lines.get(0)).containsEntry("role", "INVENTORY_LOSS");
        assertThat((BigDecimal) lines.get(0).get("debit")).as("4 litres lost at the sender's cost of 30").isEqualByComparingTo("120");
        assertThat(lines.get(1)).containsEntry("role", "INVENTORY");
        assertThat(lines).allSatisfy(line -> {
            assertThat(line.get("location_id")).isEqualTo(shop);
            assertThat(line.get("org_unit_id")).as("the receiver's org unit").isEqualTo(unit);
        });

        UUID entry = jdbc.queryForObject("SELECT id FROM accounting.journal_entry WHERE organization_id = ? "
                + "AND source_doc_type = 'TRANSIT_LOSS'", UUID.class, org);
        MvcResult reversal = mvc.perform(post("/api/v1/journal-entries/" + entry + "/reverse")
                .header(HttpHeaders.AUTHORIZATION, bearer).header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content("{\"occurredAt\":\"2026-10-20T10:00:00Z\"}")).andReturn();
        assertThat(code(reversal)).isEqualTo("ACCOUNTING.ENTRY_OWNED_BY_DOCUMENT");
    }

    @Test
    @DisplayName("TENTH TEST: after a mixed run, the value in the stock ledger equals the Inventory account")
    void stockValueEqualsTheLedger() throws Exception {
        UUID warehouse = TestIdentities.location(jdbc, org, "WH", null, null, "WAREHOUSE", "HOLD_STOCK", "RECEIVE");
        adjust(warehouse, "20", "30.3333", "OPENING_BALANCE");
        adjust(shop, "7", "11.1111", "OPENING_BALANCE");
        adjust(shop, "-2", "0", "WASTAGE");
        adjust(shop, "1.5", "12", "RECOUNT");
        adjust(warehouse, "-0.25", "0", "THEFT");
        String sent = send("/api/v1/stock-transfers", """
                {"mode":"SEND","fromLocationId":"%s","toLocationId":"%s",
                 "lines":[{"productId":"%s","quantity":10}]}""".formatted(warehouse, shop, product));
        String id = json.readTree(sent).get("id").stringValue();
        send("/api/v1/stock-transfers/" + id + "/receive", "{\"lines\":[{\"lineNo\":1,\"quantity\":7}]}");

        List<Map<String, Object>> loss = entryLines("TRANSIT_LOSS");
        assertThat(loss).as("one write-off entry for the short receipt").hasSize(2);
        assertThat(loss.get(0)).containsEntry("role", "INVENTORY_LOSS");
        assertThat(loss).allSatisfy(line -> assertThat(line.get("location_id")).as("charged to the receiver").isEqualTo(shop));

        BigDecimal ledgerValue = jdbc.queryForObject("""
                SELECT coalesce(sum(m.total_cost), 0) FROM inventory.stock_movement m
                JOIN organization.location l ON l.id = m.location_id WHERE l.organization_id = ?
                """, BigDecimal.class, org);
        BigDecimal inventoryAccount = jdbc.queryForObject("""
                SELECT coalesce(sum(jl.debit - jl.credit), 0) FROM accounting.journal_line jl
                JOIN accounting.account a ON a.id = jl.account_id
                WHERE a.organization_id = ? AND a.role = 'INVENTORY'
                """, BigDecimal.class, org);
        assertThat(inventoryAccount).as("GL Inventory == sum of the stock ledger's signed total_cost")
                .isEqualByComparingTo(ledgerValue);
        BigDecimal trial = jdbc.queryForObject("""
                SELECT coalesce(sum(jl.debit - jl.credit), 0) FROM accounting.journal_line jl
                JOIN accounting.journal_entry e ON e.id = jl.journal_entry_id WHERE e.organization_id = ?
                """, BigDecimal.class, org);
        assertThat(trial).as("the books balance").isEqualByComparingTo("0");
    }

    // ------------------------------------------------------------------ helpers

    private MvcResult adjust(UUID place, String quantity, String unitCost, String reason) throws Exception {
        return adjust(place, quantity, unitCost, reason, UUID.randomUUID().toString());
    }

    private MvcResult adjust(UUID place, String quantity, String unitCost, String reason, String key) throws Exception {
        return mvc.perform(post("/api/v1/inventory/adjustments").header(HttpHeaders.AUTHORIZATION, bearer)
                .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content("""
                        {"locationId":"%s","productId":"%s","quantity":%s,"unitCost":%s,"reasonCode":"%s"}"""
                        .formatted(place, product, quantity, unitCost, reason))).andReturn();
    }

    private String send(String path, String body) throws Exception {
        MvcResult result = mvc.perform(post(path).header(HttpHeaders.AUTHORIZATION, bearer)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isLessThan(300);
        return result.getResponse().getContentAsString();
    }

    private List<Map<String, Object>> entryLines(String sourceDocType) {
        return jdbc.queryForList("""
                SELECT a.role, l.debit, l.credit, l.location_id, l.org_unit_id
                FROM accounting.journal_entry e
                JOIN accounting.journal_line l ON l.journal_entry_id = e.id
                JOIN accounting.account a ON a.id = l.account_id
                WHERE e.organization_id = ? AND e.source_doc_type = ?
                ORDER BY e.created_at, e.id, l.line_no
                """, org, sourceDocType);
    }

    private int movements() {
        return jdbc.queryForObject("""
                SELECT count(*) FROM inventory.stock_movement m JOIN organization.location l ON l.id = m.location_id
                WHERE l.organization_id = ?""", Integer.class, org);
    }

    private BigDecimal onHand(UUID place) {
        return jdbc.queryForObject("SELECT coalesce(sum(quantity_on_hand), 0) FROM inventory.stock_balance WHERE location_id = ?",
                BigDecimal.class, place);
    }

    private void assertNothingWritten() {
        assertThat(movements()).isZero();
        assertThat(onHand(shop)).isEqualByComparingTo("0");
        assertThat(entryLines("STOCK_ADJUSTMENT")).isEmpty();
    }

    private String code(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString()).path("code").stringValue();
    }
}
