package com.oakebase.sales;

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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Posting rules steer the sales postings (core plan 43, X1c): revenue and cost of goods by product category, the settlement
 * account by payment method and place - a till per shop, a wallet per provider. Everything a rule does not name keeps the
 * account mapped to the role; the rule that chose an account is stamped on the line; one organization's rules never touch
 * another's. Rules are seeded by raw SQL and the journals read back by raw SQL; {@code SalesPostingGoldenIT} separately holds
 * that with no rule nothing changes.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("sales postings steered by posting rules")
class SalesPostingRulesIT extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private TokenIssuer tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ObjectMapper json;

    private String bearer;
    private UUID org;
    private UUID orgB;
    private UUID unit;
    private UUID shop;
    private UUID shop2;
    private UUID litre;
    private UUID milkCategory;
    private UUID gheeCategory;
    private UUID milk;
    private UUID ghee;
    private UUID salt;            // no category
    private UUID sample;          // no category, stock held at a cost of 0
    private UUID otherUnit;
    private UUID shop3;           // answers to otherUnit, not to unit
    private UUID customer;
    private UUID milkSales;
    private UUID gheeSales;
    private UUID milkCogs;
    private UUID tillShop;
    private UUID wallet;
    private final String now = Instant.now().minus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS).toString();

    @BeforeEach
    void seed() {
        bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
        org = TestIdentities.organization(jdbc, "SPR");
        orgB = TestIdentities.organization(jdbc, "SPB");
        for (UUID organization : List.of(org, orgB)) {
            TestIdentities.withBooks(jdbc, organization);
            TestIdentities.transitLocation(jdbc, organization);
            for (String[] account : new String[][]{
                    {"5000", "COGS", "EXPENSE", "DEBIT", "COGS"}, {"1100", "AR", "ASSET", "DEBIT", "AR_CONTROL"},
                    {"4000", "Sales", "INCOME", "CREDIT", "SALES_REVENUE"}, {"1110", "Cash", "ASSET", "DEBIT", "CASH"},
                    {"1120", "Bank", "ASSET", "DEBIT", "BANK"}}) {
                jdbc.update("INSERT INTO accounting.account (organization_id, code, name, account_type, normal_balance, role) VALUES (?, ?, ?, ?, ?, ?)",
                        organization, account[0], account[1], account[2], account[3], account[4]);
            }
        }
        unit = TestIdentities.orgUnit(jdbc, org, "U", null);
        shop = TestIdentities.location(jdbc, org, "SH", null, unit, "STORE", "HOLD_STOCK", "SELL", "RECEIVE");
        shop2 = TestIdentities.location(jdbc, org, "S2", null, unit, "STORE", "HOLD_STOCK", "SELL", "RECEIVE");
        litre = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, 'Litre') RETURNING id", UUID.class, UniqueCode.of("L"));
        milkCategory = category("Milk");
        gheeCategory = category("Ghee");
        milk = product("MILK", milkCategory);
        ghee = product("GHEE", gheeCategory);
        salt = product("SALT", null);
        sample = product("SAMPLE", null);
        otherUnit = TestIdentities.orgUnit(jdbc, org, "V", null);
        shop3 = TestIdentities.location(jdbc, org, "S3", null, otherUnit, "STORE", "HOLD_STOCK", "SELL", "RECEIVE");
        for (UUID shopId : List.of(shop, shop2, shop3)) {
            stock(shopId, milk, "50.0000");
            stock(shopId, ghee, "300.0000");
            stock(shopId, salt, "10.0000");
            stock(shopId, sample, "0.0000");
        }
        customer = jdbc.queryForObject("INSERT INTO customer.customer (organization_id, code, name) VALUES (?, ?, 'Shop A') RETURNING id",
                UUID.class, org, UniqueCode.of("CU"));
        milkSales = account(org, "4110", "Milk sales", "INCOME", "CREDIT");
        gheeSales = account(org, "4120", "Ghee sales", "INCOME", "CREDIT");
        milkCogs = account(org, "5110", "COGS - milk", "EXPENSE", "DEBIT");
        tillShop = account(org, "1111", "Till - shop", "ASSET", "DEBIT");
        wallet = account(org, "1121", "bKash wallet", "ASSET", "DEBIT");
    }

    private UUID category(String name) {
        return jdbc.queryForObject("INSERT INTO catalog.category (organization_id, code, name) VALUES (?, ?, ?) RETURNING id",
                UUID.class, org, UniqueCode.of("CT"), name);
    }

    private UUID product(String code, UUID category) {
        return jdbc.queryForObject("INSERT INTO catalog.product (organization_id, code, name, base_uom_id, category_id) VALUES (?, ?, ?, ?, ?) RETURNING id",
                UUID.class, org, UniqueCode.of(code), code, litre, category);
    }

    private void stock(UUID location, UUID product, String cost) {
        jdbc.update("INSERT INTO inventory.stock_balance (location_id, product_id, quantity_on_hand, avg_unit_cost) VALUES (?, ?, 1000, " + cost + ")",
                location, product);
    }

    private UUID account(UUID organization, String code, String name, String type, String normal) {
        return jdbc.queryForObject("INSERT INTO accounting.account (organization_id, code, name, account_type, normal_balance) VALUES (?, ?, ?, ?, ?) RETURNING id",
                UUID.class, organization, code, name, type, normal);
    }

    private UUID rule(UUID organization, String role, UUID location, UUID category, String payment, UUID account) {
        return jdbc.queryForObject("""
                INSERT INTO accounting.posting_rule (organization_id, role, location_id, product_category_id, payment_method, account_id)
                VALUES (?, ?, ?, ?, ?, ?) RETURNING id
                """, UUID.class, organization, role, location, category, payment, account);
    }

    // ------------------------------------------------------------------ revenue and cost of goods by category

    @Test
    @DisplayName("an invoice of milk, ghee and an uncategorised product posts revenue to three accounts by category; the receivable stays one line; the rules are stamped")
    void revenueByCategory() throws Exception {
        UUID milkRule = rule(org, "SALES_REVENUE", null, milkCategory, null, milkSales);
        UUID gheeRule = rule(org, "SALES_REVENUE", null, gheeCategory, null, gheeSales);
        String invoice = sell(shop, List.of(line(milk, 10, 70), line(ghee, 2, 450), line(salt, 5, 20)));

        List<Map<String, Object>> lines = lines("SALES_INVOICE", invoice);
        assertThat(lines).hasSize(4);
        assertThat(lines.get(0)).containsEntry("role", "AR_CONTROL");
        assertThat((BigDecimal) lines.get(0).get("debit")).isEqualByComparingTo("1700");
        assertThat(lines.get(1)).containsEntry("account_id", milkSales).containsEntry("determination_rule_id", milkRule);
        assertThat((BigDecimal) lines.get(1).get("credit")).isEqualByComparingTo("700");
        assertThat(lines.get(2)).containsEntry("account_id", gheeSales).containsEntry("determination_rule_id", gheeRule);
        assertThat((BigDecimal) lines.get(2).get("credit")).isEqualByComparingTo("900");
        assertThat(lines.get(3)).containsEntry("role", "SALES_REVENUE").containsEntry("determination_rule_id", null);
        assertThat((BigDecimal) lines.get(3).get("credit")).as("the product with no category keeps the default account").isEqualByComparingTo("100");
    }

    @Test
    @DisplayName("two products of one category with one rule post one revenue line, not two")
    void sameCategorySameLine() throws Exception {
        UUID milk2 = product("MILK2", milkCategory);
        stock(shop, milk2, "55.0000");
        rule(org, "SALES_REVENUE", null, milkCategory, null, milkSales);

        String invoice = sell(shop, List.of(line(milk, 10, 70), line(milk2, 4, 80)));

        List<Map<String, Object>> lines = lines("SALES_INVOICE", invoice);
        assertThat(lines).hasSize(2);
        assertThat(lines.get(1)).containsEntry("account_id", milkSales);
        assertThat((BigDecimal) lines.get(1).get("credit")).isEqualByComparingTo("1020");
    }

    @Test
    @DisplayName("a revenue rule for one place steers that place's invoices only")
    void revenueByPlace() throws Exception {
        rule(org, "SALES_REVENUE", shop2, null, null, milkSales);

        String atShop = sell(shop, List.of(line(milk, 1, 70)));
        String atShop2 = sell(shop2, List.of(line(milk, 1, 70)));

        assertThat(lines("SALES_INVOICE", atShop).get(1)).containsEntry("role", "SALES_REVENUE");
        assertThat(lines("SALES_INVOICE", atShop2).get(1)).containsEntry("account_id", milkSales);
    }

    @Test
    @DisplayName("a delivery of milk and ghee posts cost of goods to the account the rules choose by category and the inventory credit as one line")
    void cogsByCategory() throws Exception {
        UUID rule = rule(org, "COGS", null, milkCategory, null, milkCogs);
        sell(shop, List.of(line(milk, 10, 70), line(ghee, 2, 450)));

        List<Map<String, Object>> lines = deliveryLines();
        assertThat(lines).hasSize(3);
        assertThat(lines.get(0)).containsEntry("account_id", milkCogs).containsEntry("determination_rule_id", rule);
        assertThat((BigDecimal) lines.get(0).get("debit")).isEqualByComparingTo("500");
        assertThat(lines.get(1)).containsEntry("role", "COGS").containsEntry("determination_rule_id", null);
        assertThat((BigDecimal) lines.get(1).get("debit")).isEqualByComparingTo("600");
        assertThat(lines.get(2)).containsEntry("role", "INVENTORY");
        assertThat((BigDecimal) lines.get(2).get("credit")).as("inventory is a control account: one line for the whole cost").isEqualByComparingTo("1100");
    }

    @Test
    @DisplayName("a cost-of-goods rule for one place steers that place's deliveries only")
    void cogsByPlace() throws Exception {
        rule(org, "COGS", shop2, null, null, milkCogs);

        sell(shop, List.of(line(milk, 1, 70)));
        assertThat(deliveryLines().get(0)).containsEntry("role", "COGS");
        sell(shop2, List.of(line(milk, 1, 70)));
        assertThat(deliveryLines().get(0)).containsEntry("account_id", milkCogs);
    }

    // ------------------------------------------------------------------ zero amounts (audit finding)

    @Test
    @DisplayName("a delivery that includes a zero-cost product still posts once a category rule exists: the zero share is left out, not refused with a 400")
    void zeroCostLineWithARule() throws Exception {
        UUID rule = rule(org, "COGS", null, milkCategory, null, milkCogs);

        sell(shop, List.of(line(milk, 10, 70), line(sample, 5, 0)));

        List<Map<String, Object>> lines = deliveryLines();
        assertThat(lines).as("cost of goods for milk, inventory for the whole cost - nothing for the free sample").hasSize(2);
        assertThat(lines.get(0)).containsEntry("account_id", milkCogs).containsEntry("determination_rule_id", rule);
        assertThat((BigDecimal) lines.get(0).get("debit")).isEqualByComparingTo("500");
        assertThat((BigDecimal) lines.get(1).get("credit")).isEqualByComparingTo("500");
    }

    @Test
    @DisplayName("a rule for the zero-cost product's own category makes no difference to the delivery either")
    void ruleOnTheZeroLinesOwnCategory() throws Exception {
        UUID samples = category("Samples");
        jdbc.update("UPDATE catalog.product SET category_id = ? WHERE id = ?", samples, sample);
        rule(org, "COGS", null, milkCategory, null, milkCogs);
        rule(org, "COGS", null, samples, null, account(org, "5120", "COGS - samples", "EXPENSE", "DEBIT"));

        sell(shop, List.of(line(milk, 10, 70), line(sample, 5, 0)));

        assertThat(deliveryLines()).hasSize(2);
    }

    @Test
    @DisplayName("an invoice that includes a free line (price 0) still posts once a revenue rule exists: no zero revenue line, and the receivable carries the whole amount")
    void freeLineWithARule() throws Exception {
        UUID rule = rule(org, "SALES_REVENUE", null, milkCategory, null, milkSales);

        String invoice = sell(shop, List.of(line(milk, 10, 70), line(salt, 3, 0)));

        List<Map<String, Object>> lines = lines("SALES_INVOICE", invoice);
        assertThat(lines).hasSize(2);
        assertThat(lines.get(0)).containsEntry("role", "AR_CONTROL");
        assertThat((BigDecimal) lines.get(0).get("debit")).isEqualByComparingTo("700");
        assertThat(lines.get(1)).containsEntry("account_id", milkSales).containsEntry("determination_rule_id", rule);
        assertThat((BigDecimal) lines.get(1).get("credit")).isEqualByComparingTo("700");
    }

    // ------------------------------------------------------------------ org unit

    @Test
    @DisplayName("a rule for an org unit steers the cost, the revenue and the till of the places that unit answers for - and not another unit's places")
    void byOrgUnit() throws Exception {
        UUID cogsRule = unitRule("COGS", milkCogs);
        UUID revenueRule = unitRule("SALES_REVENUE", milkSales);
        UUID cashRule = unitRule("CASH", tillShop);

        String inUnit = sell(shop, List.of(line(milk, 1, 70)));
        String receiptInUnit = receipt(shop, "CASH", 70, inUnit);
        String elsewhere = sell(shop3, List.of(line(milk, 1, 70)));
        String receiptElsewhere = receipt(shop3, "CASH", 70, elsewhere);

        assertThat(lines("SALES_INVOICE", inUnit).get(1)).containsEntry("account_id", milkSales).containsEntry("determination_rule_id", revenueRule);
        assertThat(lines("RECEIPT", receiptInUnit).get(0)).containsEntry("account_id", tillShop).containsEntry("determination_rule_id", cashRule);
        assertThat(lines("SALES_INVOICE", elsewhere).get(1)).as("the other unit's shop keeps the default").containsEntry("role", "SALES_REVENUE");
        assertThat(lines("RECEIPT", receiptElsewhere).get(0)).containsEntry("role", "CASH");
        List<UUID> costAccounts = jdbc.queryForList(
                "SELECT l.account_id FROM accounting.journal_entry e JOIN accounting.journal_line l ON l.journal_entry_id = e.id "
                        + "WHERE e.organization_id = ? AND e.source_doc_type = 'DELIVERY' AND l.debit > 0 ORDER BY e.created_at, e.id",
                UUID.class, org);
        assertThat(costAccounts).as("the delivery in the unit was steered by %s, the other unit's was not", cogsRule).hasSize(2);
        assertThat(costAccounts.get(0)).isEqualTo(milkCogs);
        assertThat(costAccounts.get(1)).isNotEqualTo(milkCogs);
    }

    private UUID unitRule(String role, UUID account) {
        return jdbc.queryForObject("INSERT INTO accounting.posting_rule (organization_id, role, org_unit_id, account_id) VALUES (?, ?, ?, ?) RETURNING id",
                UUID.class, org, role, unit, account);
    }

    // ------------------------------------------------------------------ a rule that cannot be used refuses the document and records nothing

    @Test
    @DisplayName("a delivery whose cost rule has an unusable account is refused with 409 and leaves no delivery, no stock movement and no journal entry")
    void unusableAccountOnADelivery() throws Exception {
        rule(org, "COGS", null, milkCategory, null, milkCogs);
        jdbc.update("UPDATE accounting.account SET status = 'ARCHIVED' WHERE id = ?", milkCogs);
        List<String> order = confirmedOrder(shop, List.of(line(milk, 4, 70)));

        MvcResult refused = deliveryResult(order, List.of(line(milk, 4, 70)));

        assertThat(refused.getResponse().getStatus()).isEqualTo(409);
        assertThat(json.readTree(refused.getResponse().getContentAsString()).get("code").stringValue())
                .isEqualTo("ACCOUNTING.POSTING_RULE_ACCOUNT_UNUSABLE");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sales.delivery WHERE organization_id = ?", Integer.class, org)).isZero();
        assertThat(jdbc.queryForObject("SELECT quantity_on_hand FROM inventory.stock_balance WHERE location_id = ? AND product_id = ?",
                BigDecimal.class, shop, milk)).isEqualByComparingTo("1000");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM accounting.journal_entry WHERE organization_id = ? AND source_doc_type = 'DELIVERY'",
                Integer.class, org)).isZero();
    }

    @Test
    @DisplayName("a receipt whose settlement rule has an unusable account is refused with 409 and records no receipt and no allocation")
    void unusableAccountOnAReceipt() throws Exception {
        String invoice = sell(shop, List.of(line(milk, 1, 70)));
        rule(org, "CASH", shop, null, "CASH", tillShop);
        jdbc.update("UPDATE accounting.account SET status = 'ARCHIVED' WHERE id = ?", tillShop);

        MvcResult refused = receiptResult(shop, "CASH", 70, invoice);

        assertThat(refused.getResponse().getStatus()).isEqualTo(409);
        assertThat(json.readTree(refused.getResponse().getContentAsString()).get("code").stringValue())
                .isEqualTo("ACCOUNTING.POSTING_RULE_ACCOUNT_UNUSABLE");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sales.customer_receipt WHERE organization_id = ?", Integer.class, org)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM accounting.journal_entry WHERE organization_id = ? AND source_doc_type = 'RECEIPT'",
                Integer.class, org)).isZero();
    }

    // ------------------------------------------------------------------ settlement

    @Test
    @DisplayName("cash received at one shop goes to that shop's till; at another shop, and bank receipts, keep the pooled accounts")
    void tillPerShop() throws Exception {
        UUID rule = rule(org, "CASH", shop, null, "CASH", tillShop);
        String atShop = sell(shop, List.of(line(milk, 1, 70)));
        String atShop2 = sell(shop2, List.of(line(milk, 1, 70)));

        String r1 = receipt(shop, "CASH", 70, atShop);
        String r2 = receipt(shop2, "CASH", 70, atShop2);

        assertThat(lines("RECEIPT", r1).get(0)).containsEntry("account_id", tillShop).containsEntry("determination_rule_id", rule);
        assertThat(lines("RECEIPT", r2).get(0)).containsEntry("role", "CASH").containsEntry("determination_rule_id", null);
        assertThat(lines("RECEIPT", r1).get(1)).containsEntry("role", "AR_CONTROL");
    }

    @Test
    @DisplayName("mobile banking settles into its own wallet while a bank transfer keeps the pooled bank account")
    void walletPerProvider() throws Exception {
        rule(org, "BANK", null, null, "MOBILE_BANKING", wallet);
        String invoice = sell(shop, List.of(line(milk, 2, 70)));

        String mobile = receipt(shop, "MOBILE_BANKING", 70, invoice);
        String transfer = receipt(shop, "BANK_TRANSFER", 70, invoice);

        assertThat(lines("RECEIPT", mobile).get(0)).containsEntry("account_id", wallet);
        assertThat(lines("RECEIPT", transfer).get(0)).containsEntry("role", "BANK");
    }

    @Test
    @DisplayName("a quick sale paid in cash uses the same rules: revenue by category and the shop's till, in one call")
    void quickSale() throws Exception {
        rule(org, "SALES_REVENUE", null, milkCategory, null, milkSales);
        rule(org, "CASH", shop, null, "CASH", tillShop);

        JsonNode sale = json.readTree(send("/api/v1/sales-orders/quick-sale", """
                {"organizationId":"%s","locationId":"%s","customerId":"%s","occurredAt":"%s",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":5,"unitPrice":75}],
                 "amountPaidNow":375,"paymentMethod":"CASH"}""".formatted(org, shop, customer, now, milk, litre)));

        assertThat(lines("SALES_INVOICE", sale.get("invoice").get("id").stringValue()).get(1)).containsEntry("account_id", milkSales);
        assertThat(lines("RECEIPT", sale.get("receipt").get("id").stringValue()).get(0)).containsEntry("account_id", tillShop);
    }

    // ------------------------------------------------------------------ organization first, the life of a rule, refusals

    @Test
    @DisplayName("another organization's rule never steers this one, even on the same category")
    void organizationsAreIndependent() throws Exception {
        UUID revenueB = account(orgB, "4110", "B milk sales", "INCOME", "CREDIT");
        // A repair-script slip: B's rule naming A's category. It must still not touch A.
        rule(orgB, "SALES_REVENUE", null, milkCategory, null, revenueB);

        String invoice = sell(shop, List.of(line(milk, 1, 70)));

        assertThat(lines("SALES_INVOICE", invoice).get(1)).containsEntry("role", "SALES_REVENUE").containsEntry("determination_rule_id", null);
    }

    @Test
    @DisplayName("an archived rule no longer steers")
    void archivedRule() throws Exception {
        UUID rule = rule(org, "SALES_REVENUE", null, milkCategory, null, milkSales);
        jdbc.update("UPDATE accounting.posting_rule SET status = 'ARCHIVED' WHERE id = ?", rule);

        String invoice = sell(shop, List.of(line(milk, 1, 70)));

        assertThat(lines("SALES_INVOICE", invoice).get(1)).containsEntry("role", "SALES_REVENUE");
    }

    @Test
    @DisplayName("a rule whose account has become unusable refuses the invoice loudly and leaves no invoice behind")
    void unusableRuleAccount() throws Exception {
        rule(org, "SALES_REVENUE", null, milkCategory, null, milkSales);
        String delivered = deliver(shop, List.of(line(milk, 1, 70)));
        jdbc.update("UPDATE accounting.account SET status = 'ARCHIVED' WHERE id = ?", milkSales);

        MvcResult refused = invoiceResult(shop, delivered, List.of(line(milk, 1, 70)));

        assertThat(refused.getResponse().getStatus()).isEqualTo(409);
        assertThat(json.readTree(refused.getResponse().getContentAsString()).get("code").stringValue())
                .isEqualTo("ACCOUNTING.POSTING_RULE_ACCOUNT_UNUSABLE");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sales.sales_invoice WHERE organization_id = ?", Integer.class, org)).isZero();
    }

    @Test
    @DisplayName("a role with no account at all is still refused with sales' own named error")
    void missingRoleKeepsTheSalesError() throws Exception {
        String delivered = deliver(shop, List.of(line(milk, 1, 70)));
        jdbc.update("UPDATE accounting.account SET role = NULL WHERE organization_id = ? AND role = 'SALES_REVENUE'", org);

        MvcResult refused = invoiceResult(shop, delivered, List.of(line(milk, 1, 70)));

        assertThat(refused.getResponse().getStatus()).isEqualTo(409);
        assertThat(json.readTree(refused.getResponse().getContentAsString()).get("code").stringValue())
                .isEqualTo("SALES.REQUIRED_ACCOUNT_NOT_CONFIGURED");
    }

    // ------------------------------------------------------------------ helpers

    private record Item(UUID product, int quantity, int price) {
    }

    private static Item line(UUID product, int quantity, int price) {
        return new Item(product, quantity, price);
    }

    /** Order -> confirm -> deliver; returns what the invoice step needs (the delivery id), remembering line ids. */
    private final Map<String, List<String>> deliveryLineIds = new java.util.HashMap<>();

    /** Creates and confirms an order; returns its id followed by the ids of its lines. */
    private List<String> confirmedOrder(UUID place, List<Item> items) throws Exception {
        StringBuilder order = new StringBuilder();
        for (Item item : items) {
            order.append(order.isEmpty() ? "" : ",").append("{\"productId\":\"%s\",\"uomId\":\"%s\",\"quantity\":%d,\"unitPrice\":%d}"
                    .formatted(item.product(), litre, item.quantity(), item.price()));
        }
        JsonNode created = json.readTree(send("/api/v1/sales-orders", """
                {"organizationId":"%s","locationId":"%s","customerId":"%s","occurredAt":"%s","lines":[%s]}"""
                .formatted(org, place, customer, now, order)));
        String orderId = created.get("id").stringValue();
        JsonNode confirmed = json.readTree(send("/api/v1/sales-orders/" + orderId + "/confirm", null));
        List<String> ids = new java.util.ArrayList<>(List.of(orderId));
        confirmed.get("lines").forEach(l -> ids.add(l.get("id").stringValue()));
        return ids;
    }

    /** Posts the delivery of a confirmed order (see {@link #confirmedOrder}) without judging the answer. */
    private MvcResult deliveryResult(List<String> order, List<Item> items) throws Exception {
        StringBuilder deliveryBody = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            deliveryBody.append(i == 0 ? "" : ",").append("{\"salesOrderLineId\":\"%s\",\"quantity\":%d}"
                    .formatted(order.get(i + 1), items.get(i).quantity()));
        }
        return mvc.perform(post("/api/v1/deliveries").header(HttpHeaders.AUTHORIZATION, bearer)
                .header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON).content("""
                        {"salesOrderId":"%s","occurredAt":"%s","memo":"t","lines":[%s]}""".formatted(order.getFirst(), now, deliveryBody))).andReturn();
    }

    private String deliver(UUID place, List<Item> items) throws Exception {
        List<String> order = confirmedOrder(place, items);
        MvcResult result = deliveryResult(order, items);
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isLessThan(300);
        JsonNode delivery = json.readTree(result.getResponse().getContentAsString());
        List<String> ids = new java.util.ArrayList<>();
        delivery.get("lines").forEach(l -> ids.add(l.get("id").stringValue()));
        deliveryLineIds.put(delivery.get("id").stringValue(), ids);
        return delivery.get("id").stringValue();
    }

    private MvcResult invoiceResult(UUID place, String deliveryId, List<Item> items) throws Exception {
        List<String> ids = deliveryLineIds.get(deliveryId);
        StringBuilder invoiceLines = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            invoiceLines.append(i == 0 ? "" : ",").append("{\"deliveryLineId\":\"%s\",\"quantity\":%d,\"unitPrice\":%d}"
                    .formatted(ids.get(i), items.get(i).quantity(), items.get(i).price()));
        }
        return mvc.perform(post("/api/v1/sales-invoices").header(HttpHeaders.AUTHORIZATION, bearer)
                .header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON).content("""
                        {"organizationId":"%s","locationId":"%s","customerId":"%s","occurredAt":"%s","memo":"t","lines":[%s]}"""
                        .formatted(org, place, customer, now, invoiceLines))).andReturn();
    }

    /** Order, deliver and invoice in one go; returns the invoice id. */
    private String sell(UUID place, List<Item> items) throws Exception {
        String delivered = deliver(place, items);
        MvcResult invoice = invoiceResult(place, delivered, items);
        assertThat(invoice.getResponse().getStatus()).as(invoice.getResponse().getContentAsString()).isEqualTo(201);
        return json.readTree(invoice.getResponse().getContentAsString()).get("id").stringValue();
    }

    private MvcResult receiptResult(UUID place, String method, int amount, String invoiceId) throws Exception {
        return mvc.perform(post("/api/v1/customer-receipts").header(HttpHeaders.AUTHORIZATION, bearer)
                .header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON).content("""
                        {"organizationId":"%s","locationId":"%s","customerId":"%s","amount":%d,"paymentMethod":"%s","occurredAt":"%s",
                         "paidDocumentType":"SALES_INVOICE","paidDocumentId":"%s"}""".formatted(org, place, customer, amount, method, now, invoiceId))).andReturn();
    }

    private String receipt(UUID place, String method, int amount, String invoiceId) throws Exception {
        MvcResult result = receiptResult(place, method, amount, invoiceId);
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(201);
        return json.readTree(result.getResponse().getContentAsString()).get("id").stringValue();
    }

    /** The lines of the entry a document posted, in line order. */
    private List<Map<String, Object>> lines(String sourceDocType, String documentId) {
        return jdbc.queryForList("""
                SELECT l.account_id, a.role, l.debit, l.credit, l.determination_rule_id
                FROM accounting.journal_entry e JOIN accounting.journal_line l ON l.journal_entry_id = e.id
                JOIN accounting.account a ON a.id = l.account_id
                WHERE e.source_doc_type = ? AND e.source_doc_id = ?::uuid ORDER BY l.line_no""", sourceDocType, documentId);
    }

    /** The lines of the most recent delivery's entry. */
    private List<Map<String, Object>> deliveryLines() {
        String id = jdbc.queryForObject("SELECT source_doc_id::text FROM accounting.journal_entry WHERE organization_id = ? AND source_doc_type = 'DELIVERY' ORDER BY created_at DESC, id DESC LIMIT 1",
                String.class, org);
        return lines("DELIVERY", id);
    }

    private String send(String path, String body) throws Exception {
        var request = post(path).header(HttpHeaders.AUTHORIZATION, bearer).header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON);
        MvcResult result = mvc.perform(body == null ? request : request.content(body)).andReturn();
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isLessThan(300);
        return result.getResponse().getContentAsString();
    }
}
