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
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Posting rules steer the account a supplier payment is settled from (core plan 43, X1c): a wallet per provider, a bank
 * account per channel. A payment carries no place, so the situation is the payment method alone. Everything a rule does not
 * name keeps the pooled account of the role; the rule that chose an account is stamped on the line; one organization's
 * rules never touch another's. Rules are seeded by raw SQL and the journal read back by raw SQL;
 * {@code PurchasingPostingGoldenIT} separately holds that with no rule nothing changes.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@DisplayName("supplier payments steered by posting rules")
class PurchasingPostingRulesIT extends AbstractIntegrationTest {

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
    private UUID depot;
    private UUID piece;
    private UUID product;
    private UUID supplier;
    private UUID wallet;
    private UUID headOfficeCash;
    private String purchase;
    private final Instant when = Instant.now().minus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);

    @BeforeEach
    void seed() throws Exception {
        bearer = "Bearer " + tokens.issue(PrincipalType.STAFF, TestIdentities.superAdmin(jdbc));
        org = TestIdentities.organization(jdbc, "PPR");
        orgB = TestIdentities.organization(jdbc, "PPB");
        for (UUID organization : List.of(org, orgB)) {
            TestIdentities.withBooks(jdbc, organization);
            TestIdentities.transitLocation(jdbc, organization);
            for (String[] account : new String[][]{
                    {"2000", "AP", "LIABILITY", "CREDIT", "AP_CONTROL"}, {"1000", "Bank", "ASSET", "DEBIT", "BANK"},
                    {"1010", "Cash", "ASSET", "DEBIT", "CASH"}}) {
                jdbc.update("INSERT INTO accounting.account (organization_id, code, name, account_type, normal_balance, role) VALUES (?, ?, ?, ?, ?, ?)",
                        organization, account[0], account[1], account[2], account[3], account[4]);
            }
        }
        depot = TestIdentities.location(jdbc, org, "WH", null, null, "WAREHOUSE", "HOLD_STOCK", "RECEIVE");
        piece = jdbc.queryForObject("INSERT INTO catalog.uom (code, name) VALUES (?, 'Piece') RETURNING id", UUID.class, UniqueCode.of("PC"));
        product = jdbc.queryForObject("INSERT INTO catalog.product (organization_id, code, name, base_uom_id) VALUES (?, ?, 'Ghee', ?) RETURNING id",
                UUID.class, org, UniqueCode.of("GHE"), piece);
        supplier = jdbc.queryForObject("INSERT INTO supplier.supplier (organization_id, code, name) VALUES (?, ?, 'Karim') RETURNING id",
                UUID.class, org, UniqueCode.of("SUP"));
        wallet = account(org, "1021", "bKash wallet");
        headOfficeCash = account(org, "1011", "Cash - head office");
        purchase = json.readTree(send("/api/v1/direct-purchases", """
                {"organizationId":"%s","locationId":"%s","supplierId":"%s","occurredAt":"%s","memo":"t",
                 "lines":[{"productId":"%s","uomId":"%s","quantity":100,"unitCost":50.0000}]}"""
                .formatted(org, depot, supplier, when, product, piece))).get("id").stringValue();
    }

    private UUID account(UUID organization, String code, String name) {
        return jdbc.queryForObject("INSERT INTO accounting.account (organization_id, code, name, account_type, normal_balance) VALUES (?, ?, ?, 'ASSET', 'DEBIT') RETURNING id",
                UUID.class, organization, code, name);
    }

    private UUID rule(UUID organization, String role, String payment, UUID account) {
        return jdbc.queryForObject("INSERT INTO accounting.posting_rule (organization_id, role, payment_method, account_id) VALUES (?, ?, ?, ?) RETURNING id",
                UUID.class, organization, role, payment, account);
    }

    @Test
    @DisplayName("mobile banking is paid from its own wallet; a bank transfer and cash keep the pooled accounts; the rule is stamped on the line")
    void walletPerProvider() throws Exception {
        UUID rule = rule(org, "BANK", "MOBILE_BANKING", wallet);

        String mobile = pay("MOBILE_BANKING", 100);
        String transfer = pay("BANK_TRANSFER", 100);
        String cash = pay("CASH", 100);

        assertThat(settlementLine(mobile)).containsEntry("account_id", wallet).containsEntry("determination_rule_id", rule);
        assertThat(settlementLine(transfer)).containsEntry("role", "BANK").containsEntry("determination_rule_id", null);
        assertThat(settlementLine(cash)).containsEntry("role", "CASH");
    }

    @Test
    @DisplayName("cash can be paid from a different cash account by rule, and the payable stays one line")
    void cashByRule() throws Exception {
        rule(org, "CASH", "CASH", headOfficeCash);

        String payment = pay("CASH", 100);

        assertThat(settlementLine(payment)).containsEntry("account_id", headOfficeCash);
        assertThat(lines(payment)).hasSize(2);
        assertThat(lines(payment).get(0)).containsEntry("role", "AP_CONTROL");
    }

    @Test
    @DisplayName("another organization's rule never steers this one; an archived rule no longer steers")
    void isolationAndArchive() throws Exception {
        UUID walletB = account(orgB, "1021", "B wallet");
        rule(orgB, "BANK", "MOBILE_BANKING", walletB);
        UUID own = rule(org, "BANK", "MOBILE_BANKING", wallet);

        assertThat(settlementLine(pay("MOBILE_BANKING", 100))).containsEntry("account_id", wallet);
        jdbc.update("UPDATE accounting.posting_rule SET status = 'ARCHIVED' WHERE id = ?", own);
        assertThat(settlementLine(pay("MOBILE_BANKING", 100))).containsEntry("role", "BANK");
    }

    @Test
    @DisplayName("a rule whose account has become unusable refuses the payment loudly and records nothing")
    void unusableRuleAccount() throws Exception {
        rule(org, "BANK", "MOBILE_BANKING", wallet);
        jdbc.update("UPDATE accounting.account SET status = 'ARCHIVED' WHERE id = ?", wallet);

        MvcResult refused = payResult("MOBILE_BANKING", 100);

        assertThat(refused.getResponse().getStatus()).isEqualTo(409);
        assertThat(json.readTree(refused.getResponse().getContentAsString()).get("code").stringValue())
                .isEqualTo("ACCOUNTING.POSTING_RULE_ACCOUNT_UNUSABLE");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM purchasing.supplier_payment WHERE organization_id = ?", Integer.class, org)).isZero();
    }

    @Test
    @DisplayName("a role with no account at all is still refused with purchasing's own named error")
    void missingRoleKeepsThePurchasingError() throws Exception {
        jdbc.update("UPDATE accounting.account SET role = NULL WHERE organization_id = ? AND role = 'BANK'", org);

        MvcResult refused = payResult("BANK_TRANSFER", 100);

        assertThat(refused.getResponse().getStatus()).isEqualTo(409);
        assertThat(json.readTree(refused.getResponse().getContentAsString()).get("code").stringValue())
                .isEqualTo("PURCHASING.REQUIRED_ACCOUNT_NOT_CONFIGURED");
    }

    // ------------------------------------------------------------------ helpers

    private String pay(String method, int amount) throws Exception {
        MvcResult result = payResult(method, amount);
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(201);
        return json.readTree(result.getResponse().getContentAsString()).get("id").stringValue();
    }

    private MvcResult payResult(String method, int amount) throws Exception {
        return mvc.perform(post("/api/v1/supplier-payments").header(HttpHeaders.AUTHORIZATION, bearer)
                .header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON).content("""
                        {"organizationId":"%s","supplierId":"%s","amount":%d,"paymentMethod":"%s","occurredAt":"%s","memo":"t",
                         "paidDocumentType":"DIRECT_PURCHASE","paidDocumentId":"%s"}"""
                        .formatted(org, supplier, amount, method, when, purchase))).andReturn();
    }

    private List<Map<String, Object>> lines(String paymentId) {
        return jdbc.queryForList("""
                SELECT l.account_id, a.role, l.debit, l.credit, l.determination_rule_id
                FROM accounting.journal_entry e JOIN accounting.journal_line l ON l.journal_entry_id = e.id
                JOIN accounting.account a ON a.id = l.account_id
                WHERE e.source_doc_type = 'PAYMENT' AND e.source_doc_id = ?::uuid ORDER BY l.line_no""", paymentId);
    }

    /** The credit side of the payment's entry: where the money came out of. */
    private Map<String, Object> settlementLine(String paymentId) {
        return lines(paymentId).get(1);
    }

    private String send(String path, String body) throws Exception {
        var request = post(path).header(HttpHeaders.AUTHORIZATION, bearer).header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON);
        MvcResult result = mvc.perform(body == null ? request : request.content(body)).andReturn();
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isLessThan(300);
        return result.getResponse().getContentAsString();
    }
}
