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
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Posting rules steer stock postings (core plan 43, X1c): a loss goes to the account the organization's rule names for
 * its reason, product category, place or org unit; everything a rule does not name keeps the account mapped to the role;
 * the rule that chose an account is stamped on the line; and one organization's rules never touch another's. The rules are
 * seeded by raw SQL, the journals read back by raw SQL; {@code StockPostingGoldenIT} separately holds that with no rule
 * nothing changes.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("stock postings steered by posting rules")
class StockPostingRulesIT extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;

    private UUID org;
    private UUID orgB;
    private UUID unit;
    private UUID otherUnit;
    private UUID shop;
    private UUID shop2;
    private UUID milk;
    private UUID ghee;
    private UUID milkCategory;
    private UUID theftLoss;
    private UUID milkLoss;
    private UUID shop2Gain;
    private String bearer;

    @BeforeEach
    void seed() {
        bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
        org = TestIdentities.organization(jdbc, "SPR");
        orgB = TestIdentities.organization(jdbc, "SPB");
        for (UUID organization : List.of(org, orgB)) {
            TestIdentities.withBooks(jdbc, organization);
            TestIdentities.transitLocation(jdbc, organization);
        }
        unit = TestIdentities.orgUnit(jdbc, org, "U", null);
        otherUnit = TestIdentities.orgUnit(jdbc, org, "V", null);
        shop = TestIdentities.location(jdbc, org, "SH", null, unit, "STORE", "HOLD_STOCK", "SELL", "RECEIVE");
        shop2 = TestIdentities.location(jdbc, org, "S2", null, otherUnit, "STORE", "HOLD_STOCK", "SELL", "RECEIVE");
        UUID litre = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre') RETURNING id", UUID.class, UniqueCode.of("L"));
        milkCategory = jdbc.queryForObject("INSERT INTO catalog.category (organization_id, code, name) VALUES (?, ?, 'Milk') RETURNING id",
                UUID.class, org, UniqueCode.of("MK"));
        milk = product("MILK", litre, milkCategory);
        ghee = product("GHEE", litre, null);
        theftLoss = account(org, "5210", "Loss - theft", "EXPENSE", "DEBIT");
        milkLoss = account(org, "5220", "Loss - milk", "EXPENSE", "DEBIT");
        shop2Gain = account(org, "4210", "Gain - second shop", "INCOME", "CREDIT");
    }

    private UUID product(String code, UUID uom, UUID category) {
        return jdbc.queryForObject("INSERT INTO catalog.product (organization_id, code, name, base_uom_id, category_id) VALUES (?, ?, ?, ?, ?) RETURNING id",
                UUID.class, org, UniqueCode.of(code), code, uom, category);
    }

    private UUID account(UUID organization, String code, String name, String type, String normal) {
        return jdbc.queryForObject("""
                INSERT INTO accounting.account (organization_id, code, name, account_type, normal_balance) VALUES (?, ?, ?, ?, ?) RETURNING id
                """, UUID.class, organization, code, name, type, normal);
    }

    private UUID rule(UUID organization, String role, UUID location, UUID orgUnit, UUID category, String reason, UUID account) {
        return jdbc.queryForObject("""
                INSERT INTO accounting.posting_rule (organization_id, role, location_id, org_unit_id, product_category_id, reason_code, account_id)
                VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id
                """, UUID.class, organization, role, location, orgUnit, category, reason, account);
    }

    // ------------------------------------------------------------------ by reason

    @Test
    @DisplayName("a rule sends one reason's loss to its own account; every other reason keeps the Inventory Loss account; the rule is stamped on the line")
    void byReason() throws Exception {
        adjust(shop, milk, "100", "20", "OPENING_BALANCE");
        UUID rule = rule(org, "INVENTORY_LOSS", null, null, null, "THEFT", theftLoss);

        adjust(shop, milk, "-2", "0", "THEFT");
        adjust(shop, milk, "-3", "0", "WASTAGE");

        List<Map<String, Object>> theft = entry(1);
        assertThat(theft).hasSize(2);
        assertThat(theft.get(0)).containsEntry("account_id", theftLoss).containsEntry("determination_rule_id", rule);
        assertThat(theft.get(1)).containsEntry("role", "INVENTORY").containsEntry("determination_rule_id", null);
        List<Map<String, Object>> wastage = entry(2);
        assertThat(wastage.get(0)).containsEntry("role", "INVENTORY_LOSS").containsEntry("determination_rule_id", null);

        // ... and the journal API says it, so a screen can answer "why did this post there?"
        UUID theftEntry = jdbc.queryForList("SELECT id FROM accounting.journal_entry WHERE organization_id = ? ORDER BY created_at, id",
                UUID.class, org).get(1);
        var lines = json.readTree(mvc.perform(get("/api/v1/journal-entries/" + theftEntry)
                .header(HttpHeaders.AUTHORIZATION, bearer)).andReturn()
                .getResponse().getContentAsString()).get("lines");
        assertThat(lines.get(0).get("determinationRuleId").stringValue()).isEqualTo(rule.toString());
        assertThat(lines.get(1).get("determinationRuleId") == null || lines.get(1).get("determinationRuleId").isNull()).isTrue();
    }

    @Test
    @DisplayName("a rule on the gain account for one reason, and on opening equity for opening stock, both steer their entries")
    void gainAndOpeningRoles() throws Exception {
        UUID dairyEquity = account(org, "3910", "Opening equity - dairy", "EQUITY", "CREDIT");
        UUID returnsGain = account(org, "4220", "Gain - customer returns", "INCOME", "CREDIT");
        rule(org, "OPENING_BALANCE_EQUITY", null, null, null, "OPENING_BALANCE", dairyEquity);
        rule(org, "INVENTORY_GAIN", null, null, null, "CUSTOMER_RETURN", returnsGain);

        adjust(shop, milk, "10", "20", "OPENING_BALANCE");
        adjust(shop, milk, "2", "20", "CUSTOMER_RETURN");
        adjust(shop, milk, "1", "20", "RECOUNT");

        assertThat(creditedAccounts()).containsExactly(dairyEquity, returnsGain, gainAccount());
    }

    // ------------------------------------------------------------------ by place, unit, category

    @Test
    @DisplayName("a rule for one place steers that place only; the other shop keeps the default")
    void byLocation() throws Exception {
        adjust(shop, milk, "10", "20", "OPENING_BALANCE");
        adjust(shop2, milk, "10", "20", "OPENING_BALANCE");
        rule(org, "INVENTORY_GAIN", shop2, null, null, null, shop2Gain);

        adjust(shop, milk, "1", "20", "RECOUNT");
        adjust(shop2, milk, "1", "20", "RECOUNT");

        List<UUID> credited = creditedAccounts();
        assertThat(credited.subList(2, 4)).containsExactly(gainAccount(), shop2Gain);
    }

    @Test
    @DisplayName("a rule for an org unit steers the places that unit answers for, from the unit the posting is stamped with")
    void byOrgUnit() throws Exception {
        adjust(shop, milk, "10", "20", "OPENING_BALANCE");
        adjust(shop2, milk, "10", "20", "OPENING_BALANCE");
        rule(org, "INVENTORY_GAIN", null, otherUnit, null, null, shop2Gain);

        adjust(shop, milk, "1", "20", "RECOUNT");
        adjust(shop2, milk, "1", "20", "RECOUNT");

        assertThat(creditedAccounts().subList(2, 4)).containsExactly(gainAccount(), shop2Gain);
    }

    @Test
    @DisplayName("a count keeps the org unit it was opened under: after the shop moves to another unit, the rule of the OLD unit still decides (rule 19)")
    void countKeepsItsStampedUnit() throws Exception {
        adjust(shop, milk, "10", "20", "OPENING_BALANCE");
        UUID unitLoss = account(org, "5230", "Loss - unit U", "EXPENSE", "DEBIT");
        UUID otherUnitLoss = account(org, "5240", "Loss - unit V", "EXPENSE", "DEBIT");
        rule(org, "INVENTORY_LOSS", null, unit, null, null, unitLoss);
        rule(org, "INVENTORY_LOSS", null, otherUnit, null, null, otherUnitLoss);
        String count = json.readTree(send("/api/v1/stock-counts", """
                {"locationId":"%s","countedAt":"%s","prefill":"NONE","lines":[{"productId":"%s","countedQuantity":7}]}"""
                .formatted(shop, Instant.now().minus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS), milk))).get("id").stringValue();

        jdbc.update("UPDATE organization.location SET operated_by_org_unit_id = ? WHERE id = ?", otherUnit, shop);
        send("/api/v1/stock-counts/" + count + "/post", null);

        assertThat(jdbc.queryForObject("""
                SELECT l.account_id FROM accounting.journal_entry e JOIN accounting.journal_line l ON l.journal_entry_id = e.id
                WHERE e.source_doc_id = ?::uuid AND l.debit > 0""", UUID.class, count)).isEqualTo(unitLoss);
        assertThat(jdbc.queryForObject("""
                SELECT l.org_unit_id FROM accounting.journal_entry e JOIN accounting.journal_line l ON l.journal_entry_id = e.id
                WHERE e.source_doc_id = ?::uuid AND l.debit > 0""", UUID.class, count)).isEqualTo(unit);
    }

    @Test
    @DisplayName("a rule for a product category steers that category's products; a count with two products posts one pair of lines per chosen account, in one entry")
    void byCategoryInOneCount() throws Exception {
        adjust(shop, milk, "10", "20", "OPENING_BALANCE");
        adjust(shop, ghee, "4", "300", "OPENING_BALANCE");
        UUID rule = rule(org, "INVENTORY_LOSS", null, null, milkCategory, null, milkLoss);
        String count = json.readTree(send("/api/v1/stock-counts", """
                {"locationId":"%s","countedAt":"%s","prefill":"NONE","lines":[
                 {"productId":"%s","countedQuantity":8},{"productId":"%s","countedQuantity":3}]}"""
                .formatted(shop, Instant.now().minus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS), milk, ghee))).get("id").stringValue();
        send("/api/v1/stock-counts/" + count + "/post", null);

        List<Map<String, Object>> lines = jdbc.queryForList("""
                SELECT l.account_id, a.role, l.debit, l.credit, l.determination_rule_id
                FROM accounting.journal_entry e JOIN accounting.journal_line l ON l.journal_entry_id = e.id
                JOIN accounting.account a ON a.id = l.account_id
                WHERE e.source_doc_id = ?::uuid ORDER BY l.line_no""", count);
        assertThat(lines).as("two chosen loss accounts, so two pairs of lines in the one entry").hasSize(4);
        assertThat(lines.get(0)).containsEntry("account_id", milkLoss).containsEntry("determination_rule_id", rule);
        assertThat((BigDecimal) lines.get(0).get("debit")).isEqualByComparingTo("40");
        assertThat(lines.get(1)).containsEntry("role", "INVENTORY");
        assertThat(lines.get(2)).containsEntry("role", "INVENTORY_LOSS").containsEntry("determination_rule_id", null);
        assertThat((BigDecimal) lines.get(2).get("debit")).isEqualByComparingTo("300");
    }

    // ------------------------------------------------------------------ organization first, and the life of a rule

    @Test
    @DisplayName("another organization's rule never steers this one, and each organization uses its own")
    void organizationsAreIndependent() throws Exception {
        UUID shopB = TestIdentities.location(jdbc, orgB, "SB", null, null, "STORE", "HOLD_STOCK", "SELL", "RECEIVE");
        UUID litre = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre') RETURNING id", UUID.class, UniqueCode.of("L"));
        UUID milkB = jdbc.queryForObject("INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, 'Milk', ?) RETURNING id",
                UUID.class, orgB, UniqueCode.of("MB"), litre);
        UUID theftLossB = account(orgB, "5210", "B theft", "EXPENSE", "DEBIT");
        rule(orgB, "INVENTORY_LOSS", null, null, null, "THEFT", theftLossB);
        adjust(shop, milk, "10", "20", "OPENING_BALANCE");
        adjust(shopB, milkB, "10", "20", "OPENING_BALANCE");

        adjust(shop, milk, "-1", "0", "THEFT");
        adjust(shopB, milkB, "-1", "0", "THEFT");

        assertThat(entry(1).getFirst()).as("A has no theft rule").containsEntry("role", "INVENTORY_LOSS");
        assertThat(jdbc.queryForObject("""
                SELECT l.account_id FROM accounting.journal_entry e JOIN accounting.journal_line l ON l.journal_entry_id = e.id
                WHERE e.organization_id = ? AND e.source_doc_type = 'STOCK_ADJUSTMENT' AND l.debit > 0""", UUID.class, orgB))
                .as("B's rule steers B").isEqualTo(theftLossB);
    }

    @Test
    @DisplayName("an archived rule no longer steers; brought back, it does again")
    void archivedRule() throws Exception {
        adjust(shop, milk, "100", "20", "OPENING_BALANCE");
        UUID rule = rule(org, "INVENTORY_LOSS", null, null, null, "THEFT", theftLoss);
        jdbc.update("UPDATE accounting.posting_rule SET status = 'ARCHIVED' WHERE id = ?", rule);
        adjust(shop, milk, "-1", "0", "THEFT");
        jdbc.update("UPDATE accounting.posting_rule SET status = 'ACTIVE' WHERE id = ?", rule);
        adjust(shop, milk, "-1", "0", "THEFT");

        assertThat(entry(1).getFirst()).as("rule archived").containsEntry("role", "INVENTORY_LOSS");
        assertThat(entry(2).getFirst()).as("rule active again").containsEntry("account_id", theftLoss);
    }

    @Test
    @DisplayName("a rule whose account has become unusable refuses the adjustment loudly and the stock does not move")
    void unusableRuleAccount() throws Exception {
        adjust(shop, milk, "10", "20", "OPENING_BALANCE");
        rule(org, "INVENTORY_LOSS", null, null, null, "THEFT", theftLoss);
        jdbc.update("UPDATE accounting.account SET status = 'ARCHIVED' WHERE id = ?", theftLoss);

        MvcResult refused = adjustResult(shop, milk, "-1", "0", "THEFT");

        assertThat(refused.getResponse().getStatus()).isEqualTo(409);
        assertThat(json.readTree(refused.getResponse().getContentAsString()).get("code").stringValue())
                .isEqualTo("ACCOUNTING.POSTING_RULE_ACCOUNT_UNUSABLE");
        assertThat(jdbc.queryForObject("SELECT coalesce(sum(quantity_on_hand), 0) FROM inventory.stock_balance WHERE location_id = ? AND product_id = ?",
                BigDecimal.class, shop, milk)).as("the failed adjustment rolled back").isEqualByComparingTo("10");
    }

    // ------------------------------------------------------------------ helpers

    private UUID gainAccount() {
        return jdbc.queryForObject("SELECT id FROM accounting.account WHERE organization_id = ? AND role = 'INVENTORY_GAIN'", UUID.class, org);
    }

    /** The credited account of every entry of this organization, in posting order - the gain / equity side of the gains. */
    private List<UUID> creditedAccounts() {
        return jdbc.queryForList("""
                SELECT l.account_id FROM accounting.journal_entry e JOIN accounting.journal_line l ON l.journal_entry_id = e.id
                WHERE e.organization_id = ? AND l.credit > 0 ORDER BY e.created_at, e.id, l.line_no""", UUID.class, org);
    }

    /** The lines of this organization's {@code n}th journal entry (from 0), in posting order - one entry per adjustment. */
    private List<Map<String, Object>> entry(int n) {
        UUID id = jdbc.queryForList("SELECT id FROM accounting.journal_entry WHERE organization_id = ? ORDER BY created_at, id",
                UUID.class, org).get(n);
        return jdbc.queryForList("""
                SELECT l.account_id, a.role, l.debit, l.credit, l.determination_rule_id
                FROM accounting.journal_line l JOIN accounting.account a ON a.id = l.account_id
                WHERE l.journal_entry_id = ? ORDER BY l.line_no""", id);
    }

    private void adjust(UUID place, UUID product, String quantity, String unitCost, String reason) throws Exception {
        assertThat(adjustResult(place, product, quantity, unitCost, reason).getResponse().getStatus()).isLessThan(300);
    }

    private MvcResult adjustResult(UUID place, UUID product, String quantity, String unitCost, String reason) throws Exception {
        return mvc.perform(post("/api/v1/inventory/adjustments").header(HttpHeaders.AUTHORIZATION, bearer)
                .header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON).content("""
                        {"locationId":"%s","productId":"%s","quantity":%s,"unitCost":%s,"reasonCode":"%s","occurredAt":"%s"}"""
                        .formatted(place, product, quantity, unitCost, reason,
                                Instant.now().minus(2, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS)))).andReturn();
    }

    private String send(String path, String body) throws Exception {
        var request = post(path).header(HttpHeaders.AUTHORIZATION, bearer).header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON);
        MvcResult result = mvc.perform(body == null ? request : request.content(body)).andReturn();
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isLessThan(300);
        return result.getResponse().getContentAsString();
    }
}
